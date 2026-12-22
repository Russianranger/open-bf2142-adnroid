// RTPatch (.rtp) applier for Battlefield 2142's BF2142_Update_1.50.exe.
//
// The update carries RTPatch Professional 7.00 files (version word 0x02bc): patch_1_05.rtp ... patch_1_40.rtp
// and PATCH.RTP (1.40 -> 1.50). They create the Northern Strike archives (*_bp1_*.zip) and patch the base
// game's common archives, which the 1.51 patch does not replace.
//
// Format and codec after rtptool (github.com/bwrsandman/rtptool, MIT, Copyright (c) bwrsandman), whose
// SPEC.md describes version 2.09. Version 7.00 differs in what we found in these files:
//   - the header has one more u32 after reserved_a (so cmd_flags is at 28; its bit 2 adds combine_id);
//   - option_flags bit 8 (0x100) adds a directory index VLI, bit 7 (0x80) a second VLI (seek); no checksum VLI;
//   - type 2 records (rtptool's RENAME) carry a whole new file as an opcode stream without a source;
//   - type 3 records (rtptool's NEW) carry no data (files the patch expects to go away; we keep them).
// The adaptive Huffman + LZSS codec (patchw32.dll's, ported in rtptool's codec.rs) and the opcode program are
// unchanged. Here the decompressor streams: the opcode interpreter pulls bytes from it, so memory stays at the
// LZSS window (8 KB) plus the source file and the output file, which are mapped.
#include "rtpatch.h"

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

static RtpLogFn g_log;
static void* g_logUser;

void rtp_set_log(RtpLogFn fn, void* user)
{
	g_log = fn;
	g_logUser = user;
}

static void logf_(const char* fmt, ...)
{
	char buf[1024];
	va_list ap;
	va_start(ap, fmt);
	vsnprintf(buf, sizeof buf, fmt, ap);
	va_end(ap);
	if (g_log)
		g_log(g_logUser, buf);
	else
		fprintf(stderr, "%s\n", buf);
}

// ---- bit reader (MSB first) ---------------------------------------------------------------------

typedef struct {
	const uint8_t* buf;
	size_t pos, end;
	unsigned bl; // bits left in buf[pos], 1..8
	int error;
} BitIn;

static unsigned bit_in(BitIn* b)
{
	if (b->pos >= b->end) {
		b->error = 1;
		return 0;
	}
	unsigned v = (b->buf[b->pos] >> (b->bl - 1)) & 1;
	if (--b->bl == 0) {
		b->pos++;
		b->bl = 8;
	}
	return v;
}

static uint32_t bits_in(BitIn* b, unsigned n)
{
	uint32_t v = 0;
	while (n--)
		v = (v << 1) | bit_in(b);
	return v;
}

// ---- adaptive Huffman tree (a flat byte buffer laid out as patchw32.dll's) ----------------------

typedef struct {
	uint8_t* m;
	size_t size;
} Huff;

static uint32_t r16u(const Huff* t, size_t o) { return o + 1 < t->size ? (uint32_t)(t->m[o] | t->m[o + 1] << 8) : 0; }
static int32_t r16s(const Huff* t, size_t o)
{
	uint32_t v = r16u(t, o);
	return v & 0x8000 ? (int32_t)v - 0x10000 : (int32_t)v;
}
static void w16(Huff* t, size_t o, int32_t v)
{
	if (o + 1 >= t->size)
		return;
	t->m[o] = (uint8_t)v;
	t->m[o + 1] = (uint8_t)(v >> 8);
}
static size_t r32(const Huff* t, size_t o)
{
	if (o + 3 >= t->size)
		return 0;
	return (size_t)t->m[o] | (size_t)t->m[o + 1] << 8 | (size_t)t->m[o + 2] << 16 | (size_t)t->m[o + 3] << 24;
}
static void w32(Huff* t, size_t o, size_t v)
{
	if (o + 3 >= t->size)
		return;
	t->m[o] = (uint8_t)v;
	t->m[o + 1] = (uint8_t)(v >> 8);
	t->m[o + 2] = (uint8_t)(v >> 16);
	t->m[o + 3] = (uint8_t)(v >> 24);
}

static void huff_build_limits(Huff* t, size_t start)
{
	size_t gc = r32(t, 0x0c), lim = r32(t, 0x10);
	size_t num = r16u(t, 0x04);
	int32_t s3 = start == 0 ? 2 : r16s(t, lim + (start - 1) * 8) * 2;
	for (size_t level = start; level < num; level++) {
		int32_t s4 = s3 - r16s(t, gc + level * 2);
		w16(t, lim + level * 8, s4);
		s3 = s4 * 2;
		w16(t, lim + level * 8 + 2, s3);
		w16(t, lim + level * 8 + 4, s4 * 4);
		w16(t, lim + level * 8 + 6, s4 * 16);
	}
}

static int huff_init(Huff* t, unsigned escBits, size_t numLevels, uint32_t initPeriod, uint32_t updPeriod)
{
	size_t alpha = (size_t)1 << escBits;
	size_t offGroupcnt = 0x34;
	size_t offSymtab = numLevels * 2 + 0x34;
	size_t offSlot = numLevels * 6 + 0x38;
	size_t offWeight = numLevels * 6 + 0x40 + alpha * 4;
	size_t offLimit = offWeight + 4 + alpha * 2;
	t->size = offLimit + 0xC0 + 0x100;
	t->m = calloc(1, t->size);
	if (!t->m)
		return 0;
	w16(t, 0x32, (int32_t)initPeriod);
	w16(t, 0x02, (int32_t)initPeriod);
	w16(t, 0x00, (int32_t)initPeriod);
	w16(t, 0x30, (int32_t)updPeriod);
	w16(t, 0x2e, (int32_t)updPeriod);
	w16(t, 0x2c, (int32_t)updPeriod);
	w16(t, 0x06, (int32_t)escBits);
	w16(t, 0x04, (int32_t)numLevels);
	w32(t, 0x0c, offGroupcnt);
	w32(t, 0x20, offSymtab);
	w32(t, 0x1c, offSlot);
	w32(t, 0x18, offWeight);
	w32(t, 0x14, offLimit);
	w32(t, 0x10, offLimit);
	w16(t, 0x0a, 1);
	w16(t, 0x08, 1);
	w16(t, offGroupcnt, 2);
	for (size_t i = 1; i < numLevels; i++)
		w16(t, offGroupcnt + i * 2, 0);
	w32(t, offSymtab, offSlot);
	for (size_t i = 1; i <= numLevels; i++)
		w32(t, offSymtab + i * 4, offSlot + 8);
	size_t wbase = offWeight + alpha * 2;
	w32(t, offSlot, wbase);
	for (size_t i = 1; i <= alpha + 1; i++)
		w32(t, offSlot + i * 4, wbase + 2);
	for (size_t j = 0; j < alpha; j++)
		w16(t, offWeight + j * 2, (int32_t)0x8000);
	w16(t, offWeight + alpha * 2, 0);
	w16(t, offWeight + alpha * 2 + 2, 0);
	w16(t, 0x24, (int32_t)alpha);
	size_t lim = r32(t, 0x10);
	for (size_t k = 0; k < 0x30; k++)
		w32(t, lim + k * 4, 0);
	huff_build_limits(t, 0);
	return 1;
}

static int huff_update_freq(Huff* t, size_t sym)
{
	size_t w = r32(t, 0x18);
	uint32_t cur = r16u(t, w + sym * 2);
	w16(t, w + sym * 2, (int32_t)(cur + 1));
	int32_t cnt = r16s(t, 0x00) - 1;
	w16(t, 0x00, cnt);
	return (cnt & 0xFFFF) == 0;
}

static size_t huff_add_symbol(Huff* t, size_t newsym)
{
	size_t w = r32(t, 0x18), slot = r32(t, 0x1c), gc = r32(t, 0x0c), st = r32(t, 0x20);
	size_t iv = newsym * 2;
	w16(t, w + iv, 1);
	size_t nSlots = r16u(t, 0x08);
	w32(t, slot + nSlots * 4, w + iv);
	nSlots++;
	w16(t, 0x08, (int32_t)nSlots);
	if (nSlots != 2) {
		size_t nGroups = r16u(t, 0x0a);
		size_t num = r16u(t, 0x04);
		size_t u6;
		if (nGroups < num) {
			u6 = (nGroups - 1) & 0xFFFF;
			w16(t, 0x0a, (int32_t)(nGroups + 1));
		} else {
			u6 = (nGroups - 2) & 0xFFFF;
			while (r16s(t, gc + u6 * 2) == 0)
				u6 = (u6 - 1) & 0xFFFF;
		}
		w16(t, gc + u6 * 2, r16s(t, gc + u6 * 2) - 1);
		w16(t, gc + 2 + u6 * 2, r16s(t, gc + 2 + u6 * 2) + 2);
		w32(t, st + (u6 + 1) * 4, r32(t, st + (u6 + 1) * 4) - 4);
		for (size_t u = u6 + 2; u <= num; u++)
			w32(t, st + u * 4, r32(t, st + u * 4) + 4);
		return u6;
	}
	return 0;
}

static void huff_rebuild(Huff* t)
{
	size_t slot = r32(t, 0x1c), symt = r32(t, 0x20), gc = r32(t, 0x0c);
	size_t nSlots = r16u(t, 0x08);
	int32_t upd = r16s(t, 0x2c);
	size_t num = r16u(t, 0x04);
	uint32_t maxw = 0;

	w16(t, 0x2c, upd - 1);

	// A: halve the weights on schedule, find the largest
	for (size_t i = 0; i < nSlots; i++) {
		size_t p = r32(t, slot + i * 4);
		uint32_t wv = r16u(t, p);
		if (((upd - 1) & 0xFFFF) == 0) {
			wv >>= 1;
			w16(t, p, (int32_t)wv);
		}
		if (maxw < wv)
			maxw = wv;
	}

	// B: bit-radix partition of the slots by weight, descending
	if (maxw != 0) {
		uint32_t mask = 0x8000;
		while ((maxw & mask) == 0)
			mask = (mask >> 1) | 0x8000;
		size_t la = 0;
		while (la < nSlots) {
			size_t pcur = r32(t, slot + la * 4);
			if ((r16u(t, pcur) & mask) == 0) {
				size_t u17 = la + 1;
				size_t ins = la;
				if (nSlots <= u17)
					break;
				size_t u5 = ins;
				while (u17 < nSlots) {
					size_t pp = slot + u17 * 4;
					size_t p9 = r32(t, pp);
					u5 = ins;
					if ((r16u(t, p9) & mask) != 0) {
						u5 = ins + 1;
						size_t pv = r32(t, slot + ins * 4);
						w32(t, slot + ins * 4, p9);
						w32(t, pp, pv);
					}
					u17++;
					ins = u5;
				}
				if (u5 != la)
					la = u5 - 1;
				uint32_t nm = mask >> 1;
				mask = nm | 0x8000;
				if (nm & 1)
					break;
			} else {
				la++;
			}
		}
	}

	// C: rebalance the groups
	size_t la = 0;
	size_t nGroups = r16u(t, 0x0a);
	size_t ustk = (nGroups - 1) & 0xFFFF;
	int32_t moved = 0;
	if (nGroups != 0) {
		for (;;) {
			size_t pgc = gc + la * 2;
			size_t p2 = symt + la * 4;
			size_t g = r16u(t, pgc);
			if (g == 0) {
				la++;
			} else {
				size_t p1 = r32(t, p2 + 4);
				uint32_t wFirst = r16u(t, r32(t, r32(t, p2)));
				uint32_t wLast = r16u(t, r32(t, p1 - 4));
				uint32_t wLast2 = r16u(t, r32(t, p1 - 8));
				if (g < 3 || ((num - 1) & 0xFFFF) == la || wFirst < wLast + wLast2) {
					size_t p16 = p2 + 4;
					int found = 0;
					int32_t acc = (int32_t)r16u(t, r32(t, p1 - 4));
					size_t u17 = la + 2;
					while (u17 < nGroups) {
						size_t p4 = symt + u17 * 4;
						int32_t wv = r16s(t, r32(t, r32(t, p4)));
						acc = (acc - wv) & 0xFFFF;
						uint32_t g17 = r16u(t, gc + u17 * 2);
						uint32_t wn = r16u(t, r32(t, r32(t, p4) + 4));
						if (g17 > 1 && ((acc & 0x8000) != 0 || (uint32_t)acc < wn)) {
							found = 1;
							break;
						}
						u17++;
					}
					if (!found) {
						la++;
					} else {
						w16(t, pgc, r16s(t, pgc) - 1);
						moved++;
						la++;
						w32(t, p16, r32(t, p16) - 4);
						w16(t, gc + la * 2, r16s(t, gc + la * 2) + 2);
						w32(t, p2 + 8, r32(t, p2 + 8) + 4);
						if (la < ((u17 - 1) & 0xFFFF)) {
							size_t span = u17 - 1 - la;
							la += span;
							for (size_t k = 0; k < span; k++) {
								w32(t, p16 + 8, r32(t, p16 + 8) + 4);
								p16 += 4;
							}
						}
						w16(t, gc + la * 2, r16s(t, gc + la * 2) + 1);
						w32(t, p16 + 4, r32(t, p16 + 4) + 4);
						w16(t, gc + 2 + la * 2, r16s(t, gc + 2 + la * 2) - 2);
						if (r16s(t, gc + ustk * 2) == 0) {
							nGroups--;
							w16(t, 0x0a, (int32_t)nGroups);
							ustk = (ustk - 1) & 0xFFFF;
						}
						la = 0;
					}
				} else {
					moved++;
					w16(t, pgc - 2, r16s(t, pgc - 2) + 1);
					w16(t, pgc, r16s(t, pgc) - 3);
					w16(t, gc + 2 + la * 2, r16s(t, gc + 2 + la * 2) + 2);
					w32(t, p2, r32(t, p2) + 4);
					w32(t, p2 + 4, r32(t, p2 + 4) - 8);
					if (ustk == la) {
						nGroups++;
						w16(t, 0x0a, (int32_t)nGroups);
						ustk = (ustk + 1) & 0xFFFF;
					}
					la = 0;
				}
			}
			if (la >= nGroups)
				break;
		}
	}

	// tail: adjust the periods
	if (moved < 0x10) {
		if (moved < 8 && r16u(t, 0x2e) != 1) {
			w16(t, 0x02, (int32_t)(r16u(t, 0x02) << 1));
			w16(t, 0x2c, (int32_t)(r16u(t, 0x2c) >> 1));
			w16(t, 0x2e, (int32_t)(r16u(t, 0x2e) >> 1));
		}
	} else {
		w16(t, 0x02, (int32_t)r16u(t, 0x32));
		w16(t, 0x2e, (int32_t)r16u(t, 0x30));
	}
	w16(t, 0x00, (int32_t)r16u(t, 0x02));
	if (r16u(t, 0x2c) == 0)
		w16(t, 0x2c, (int32_t)r16u(t, 0x2e));
}

static int huff_decode(Huff* t, BitIn* bi, uint32_t* out)
{
	if (bi->pos >= bi->end)
		return 0;
	int32_t bl = (int32_t)bi->bl;
	int32_t val = ((1 << bl) - 1) & bi->buf[bi->pos];
	int32_t idx = bl - 1;
	int32_t tot = bl;
	size_t lim = r32(t, 0x10);
	if ((uint32_t)val < r16u(t, lim + (size_t)idx * 8)) {
		for (;;) {
			bi->pos++;
			if (bi->pos >= bi->end)
				return 0;
			idx += 8;
			tot += 8;
			val = (((val & 0xFF) << 8) | bi->buf[bi->pos]) & 0xFFFF;
			if ((uint32_t)val >= r16u(t, lim + (size_t)idx * 8))
				break;
		}
	}
	idx--;
	int32_t cnt = (tot - 1) & 0xFF;
	int32_t local3 = 0;
	if (cnt != 0) {
		for (;;) {
			size_t limOff = lim + 2 + (size_t)idx * 8;
			int32_t threshold = limOff + 1 < t->size ? (int32_t)r16u(t, limOff) : 0;
			if (val < threshold)
				break;
			idx--;
			cnt--;
			val >>= 1;
			local3++;
			if (cnt == 0)
				break;
		}
	}
	size_t symt = r32(t, 0x20);
	size_t level = (size_t)((idx + 1) & 0xFFFF);
	size_t slotArr = r32(t, symt + level * 4);
	size_t k = (size_t)(val - r16s(t, lim + level * 8)) & 0xFFFF;
	size_t p = r32(t, slotArr + k * 4);
	size_t offWeight = r32(t, 0x18);
	uint32_t sym = (uint32_t)(((p - offWeight) >> 1) & 0xFFFF);
	if (local3 == 0) {
		local3 = 8;
		bi->pos++;
	}
	bi->bl = (unsigned)local3;
	if (huff_update_freq(t, sym)) {
		huff_rebuild(t);
		huff_build_limits(t, 0);
	}
	if (sym == r16u(t, 0x24)) {
		uint32_t raw = bits_in(bi, r16u(t, 0x06));
		if (bi->error)
			return 0;
		size_t lvl = huff_add_symbol(t, raw);
		huff_build_limits(t, lvl);
		*out = raw;
		return 1;
	}
	*out = sym;
	return 1;
}

// ---- streaming LZSS decoder: the opcode program, one byte at a time -----------------------------

#define WIN 8192

typedef struct {
	BitIn bi;
	Huff lit, len, dist;
	int rawLiterals;
	unsigned distBits;
	uint8_t ring[WIN];
	uint64_t produced; // bytes produced so far
	size_t copyLeft;   // bytes left of the current back-reference
	size_t back;
	int ended;
	int error;
} Stream;

static void stream_free(Stream* s)
{
	free(s->lit.m);
	free(s->len.m);
	free(s->dist.m);
}

static int stream_init(Stream* s, const uint8_t* data, size_t size)
{
	memset(s, 0, sizeof *s);
	s->bi.buf = data;
	s->bi.end = size;
	s->bi.bl = 8;
	if (bits_in(&s->bi, 16) != 0xB59C)
		return 0;
	s->rawLiterals = bits_in(&s->bi, 8) != 0;
	bits_in(&s->bi, 8);
	uint32_t initPeriod = bits_in(&s->bi, 12);
	uint32_t updPeriod = bits_in(&s->bi, 12);
	s->distBits = bits_in(&s->bi, 4) == 8 ? 7 : 6;
	if (s->bi.error)
		return 0;
	if (!s->rawLiterals && !huff_init(&s->lit, 8, 0x10, initPeriod, updPeriod))
		return 0;
	if (!huff_init(&s->len, 6, 0x0C, initPeriod, updPeriod) || !huff_init(&s->dist, 6, 0x0C, initPeriod, updPeriod))
		return 0;
	return 1;
}

static void put(Stream* s, uint8_t b)
{
	s->ring[s->produced & (WIN - 1)] = b;
	s->produced++;
}

// Next byte of the opcode program; sets s->ended at the end-of-stream token.
static int stream_byte(Stream* s, uint8_t* out)
{
	for (;;) {
		if (s->copyLeft) {
			uint8_t b = s->produced >= s->back ? s->ring[(s->produced - s->back) & (WIN - 1)] : 0;
			put(s, b);
			s->copyLeft--;
			*out = b;
			return 1;
		}
		if (s->ended || s->error)
			return 0;
		unsigned flag = bit_in(&s->bi);
		if (s->bi.error) {
			s->error = 1;
			return 0;
		}
		if (flag == 0) {
			uint32_t sym;
			if (s->rawLiterals)
				sym = bits_in(&s->bi, 8);
			else if (!huff_decode(&s->lit, &s->bi, &sym))
				s->bi.error = 1;
			if (s->bi.error) {
				s->error = 1;
				return 0;
			}
			put(s, (uint8_t)sym);
			*out = (uint8_t)sym;
			return 1;
		}
		uint32_t lo = bits_in(&s->bi, s->distBits);
		uint32_t hi;
		if (!huff_decode(&s->dist, &s->bi, &hi) || s->bi.error) {
			s->error = 1;
			return 0;
		}
		uint32_t dist = (hi << s->distBits) | lo;
		if (dist == 0) {
			s->ended = 1;
			return 0;
		}
		uint32_t length;
		if (!huff_decode(&s->len, &s->bi, &length) || s->bi.error) {
			s->error = 1;
			return 0;
		}
		s->copyLeft = length & 0x7F;
		s->back = (size_t)dist + 1;
	}
}

static int stream_vli(Stream* s, int64_t* out)
{
	uint8_t b;
	if (!stream_byte(s, &b))
		return 0;
	int sign = b & 0x80;
	unsigned count = 0;
	for (unsigned mask = 0x40; mask && (b & mask); mask >>= 1)
		count++;
	uint64_t v;
	if (count == 0) {
		v = b & 0x3F;
	} else {
		uint64_t high = b & ((0x40u >> count) - 1);
		uint64_t tail = 0;
		for (unsigned i = 0; i < count; i++) {
			uint8_t c;
			if (!stream_byte(s, &c))
				return 0;
			tail |= (uint64_t)c << (8 * i);
		}
		v = (high << (8 * count)) | tail;
	}
	*out = sign ? -(int64_t)v : (int64_t)v;
	return 1;
}

// ---- the opcode program -------------------------------------------------------------------------

typedef struct {
	uint64_t off, len;
} Span;

typedef struct {
	Span* v;
	size_t n, cap;
} Spans;

static int spans_push(Spans* s, uint64_t off, uint64_t len)
{
	if (s->n == s->cap) {
		size_t cap = s->cap ? s->cap * 2 : 64;
		Span* v = realloc(s->v, cap * sizeof *v);
		if (!v)
			return 0;
		s->v = v;
		s->cap = cap;
	}
	s->v[s->n].off = off;
	s->v[s->n].len = len;
	s->n++;
	return 1;
}

typedef struct {
	const uint8_t* src;
	uint64_t srcSize;
	uint8_t* out;
	uint64_t outSize;
} Bufs;

static void do_copy(Bufs* b, uint64_t* pos, uint64_t srcOff, uint64_t cnt)
{
	for (uint64_t i = 0; i < cnt; i++) {
		uint64_t o = *pos + i;
		if (o >= b->outSize)
			break;
		b->out[o] = srcOff + i < b->srcSize ? b->src[srcOff + i] : 0;
	}
	*pos += cnt;
}

static void do_fill(Bufs* b, uint64_t* pos, const uint8_t* pat, unsigned plen, uint64_t cnt)
{
	for (uint64_t i = 0; i < cnt; i++) {
		uint64_t o = *pos + i;
		if (o >= b->outSize)
			break;
		b->out[o] = plen ? pat[i % plen] : 0;
	}
	*pos += cnt;
}

static void poke(Bufs* b, int64_t pos, unsigned width, int64_t delta)
{
	if (pos < 0 || (uint64_t)pos + width > b->outSize)
		return;
	uint8_t* p = b->out + pos;
	if (width == 1) {
		p[0] = (uint8_t)(p[0] + delta);
	} else if (width == 2) {
		int16_t v = (int16_t)(p[0] | p[1] << 8);
		v = (int16_t)(v + delta);
		p[0] = (uint8_t)v;
		p[1] = (uint8_t)((uint16_t)v >> 8);
	} else {
		int32_t v = (int32_t)((uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24);
		v = (int32_t)((uint32_t)v + (uint32_t)delta);
		p[0] = (uint8_t)v;
		p[1] = (uint8_t)((uint32_t)v >> 8);
		p[2] = (uint8_t)((uint32_t)v >> 16);
		p[3] = (uint8_t)((uint32_t)v >> 24);
	}
}

#define VLI(var)                                                                                                       \
	do {                                                                                                               \
		if (!stream_vli(s, &(var)))                                                                                    \
			goto truncated;                                                                                            \
	} while (0)
#define BYTE(var)                                                                                                      \
	do {                                                                                                               \
		if (!stream_byte(s, &(var)))                                                                                   \
			goto truncated;                                                                                            \
	} while (0)

static int run_program(Stream* s, Bufs* b, int64_t srcCount)
{
	uint64_t pos = 0;
	int64_t pokePos = 0;
	Spans gaps = {0}, templates = {0};
	int ok = 0;
	for (;;) {
		uint8_t op;
		if (!stream_byte(s, &op)) {
			ok = !s->error; // the stream may end without an END opcode
			break;
		}
		int64_t a, bb, c, srcIdx;
		uint8_t d8, pat[4];
		switch (op) {
		case 0x01: // END
			ok = 1;
			goto done;
		case 0x02: // SET_SOURCE
			VLI(srcIdx);
			pos = 0;
			pokePos = 0;
			break;
		case 0x03: // COPY
		case 0x04: // COPY + gap
			a = 0;
			if (op == 0x04)
				VLI(a);
			if (srcCount >= 2)
				VLI(srcIdx);
			VLI(bb);
			VLI(c);
			if (a > 0) {
				spans_push(&gaps, pos, (uint64_t)a);
				pos += (uint64_t)a;
			}
			do_copy(b, &pos, (uint64_t)bb, (uint64_t)c);
			break;
		case 0x05: // FLUSH: literal bytes into every gap
			if (b->outSize > pos)
				spans_push(&gaps, pos, b->outSize - pos);
			for (size_t i = 0; i < gaps.n; i++) {
				for (uint64_t k = 0; k < gaps.v[i].len; k++) {
					uint8_t v;
					BYTE(v);
					uint64_t o = gaps.v[i].off + k;
					if (o < b->outSize)
						b->out[o] = v;
				}
			}
			gaps.n = 0;
			break;
		case 0x06: // POKE1
			VLI(a);
			BYTE(d8);
			pokePos += a;
			poke(b, pokePos, 1, (int8_t)d8);
			break;
		case 0x07: // POKE1 x N
		case 0x0E:
			pokePos = 0;
			BYTE(d8);
			VLI(c);
			for (int64_t i = 0; i < c; i++) {
				VLI(a);
				pokePos += a;
				poke(b, pokePos, 1, (int8_t)d8);
			}
			break;
		case 0x08: // STORE
			if (srcCount >= 2)
				VLI(srcIdx);
			VLI(bb);
			VLI(c);
			spans_push(&templates, (uint64_t)bb, (uint64_t)c);
			break;
		case 0x09: // TCOPY
		case 0x0A: // TCOPY + gap
			a = 0;
			if (op == 0x0A)
				VLI(a);
			VLI(c);
			if (c < 0 || (size_t)c >= templates.n) {
				logf_("rtpatch: template %lld out of range", (long long)c);
				goto done;
			}
			if (a > 0) {
				spans_push(&gaps, pos, (uint64_t)a);
				pos += (uint64_t)a;
			}
			do_copy(b, &pos, templates.v[c].off, templates.v[c].len);
			break;
		case 0x0B: // ZFILL
		case 0x0C: // ZFILL + gap
			a = 0;
			if (op == 0x0C)
				VLI(a);
			VLI(c);
			if (a > 0) {
				spans_push(&gaps, pos, (uint64_t)a);
				pos += (uint64_t)a;
			}
			do_fill(b, &pos, NULL, 0, (uint64_t)c);
			break;
		case 0x0D: // POKE1 x N, own deltas
			pokePos = 0;
			VLI(c);
			for (int64_t i = 0; i < c; i++) {
				VLI(a);
				BYTE(d8);
				pokePos += a;
				poke(b, pokePos, 1, (int8_t)d8);
			}
			break;
		case 0x0F: // POKE16 x N
		case 0x10: { // POKE32 x N
			unsigned width = op == 0x0F ? 2 : 4;
			pokePos = 0;
			for (unsigned i = 0; i < width; i++)
				BYTE(pat[i]);
			int64_t delta = width == 2 ? (int16_t)(pat[0] | pat[1] << 8)
			                           : (int32_t)((uint32_t)pat[0] | (uint32_t)pat[1] << 8 | (uint32_t)pat[2] << 16 |
			                                       (uint32_t)pat[3] << 24);
			VLI(c);
			for (int64_t i = 0; i < c; i++) {
				VLI(a);
				pokePos += a;
				poke(b, pokePos, width, delta);
			}
			break;
		}
		case 0x11: case 0x12: case 0x13: // FILL1/2/4
		case 0x14: case 0x15: case 0x16: { // + gap
			unsigned plen = (op == 0x11 || op == 0x14) ? 1 : (op == 0x12 || op == 0x15) ? 2 : 4;
			a = 0;
			if (op >= 0x14)
				VLI(a);
			for (unsigned i = 0; i < plen; i++)
				BYTE(pat[i]);
			VLI(c);
			if (a > 0) {
				spans_push(&gaps, pos, (uint64_t)a);
				pos += (uint64_t)a;
			}
			do_fill(b, &pos, pat, plen, (uint64_t)c);
			break;
		}
		default:
			logf_("rtpatch: unknown opcode 0x%02x", op);
			goto done;
		}
	}
	goto done;
truncated:
	logf_("rtpatch: opcode stream ended early");
	ok = 0;
done:
	free(gaps.v);
	free(templates.v);
	return ok;
}

// ---- container ----------------------------------------------------------------------------------

typedef struct {
	const uint8_t* d;
	size_t size, pos;
	int error;
} Rd;

static uint8_t rd_u8(Rd* r)
{
	if (r->pos >= r->size) {
		r->error = 1;
		return 0;
	}
	return r->d[r->pos++];
}
static uint16_t rd_u16(Rd* r)
{
	uint16_t v = rd_u8(r);
	return (uint16_t)(v | rd_u8(r) << 8);
}
static uint32_t rd_u32(Rd* r)
{
	uint32_t v = rd_u16(r);
	return v | (uint32_t)rd_u16(r) << 16;
}
static const uint8_t* rd_raw(Rd* r, size_t n)
{
	if (r->pos + n > r->size) {
		r->error = 1;
		r->pos = r->size;
		return NULL;
	}
	const uint8_t* p = r->d + r->pos;
	r->pos += n;
	return p;
}
static void rd_lp(Rd* r, char* out, size_t outSize)
{
	size_t n = rd_u8(r);
	if (n == 0xFF)
		n = rd_u16(r);
	const uint8_t* p = n ? rd_raw(r, n) : NULL;
	size_t len = 0;
	if (p) {
		len = n;
		if (len && p[len - 1] == 0)
			len--;
		if (len >= outSize)
			len = outSize - 1;
		memcpy(out, p, len);
	}
	out[len] = 0;
}
static int64_t rd_vli(Rd* r)
{
	uint8_t b = rd_u8(r);
	int sign = b & 0x80;
	unsigned count = 0;
	for (unsigned mask = 0x40; mask && (b & mask); mask >>= 1)
		count++;
	uint64_t v;
	if (count == 0) {
		v = b & 0x3F;
	} else {
		uint64_t high = b & ((0x40u >> count) - 1);
		uint64_t tail = 0;
		for (unsigned i = 0; i < count; i++)
			tail |= (uint64_t)rd_u8(r) << (8 * i);
		v = (high << (8 * count)) | tail;
	}
	return sign ? -(int64_t)v : (int64_t)v;
}

typedef struct {
	uint32_t size;
	uint32_t w1, w2;
} Entry;

static void rd_entry(Rd* r, int extra, Entry* e)
{
	const uint8_t* b24 = rd_raw(r, 24);
	const uint8_t* b10 = rd_raw(r, 10);
	if (!b24 || !b10)
		return;
	e->size = (uint32_t)b24[16] | (uint32_t)b24[17] << 8 | (uint32_t)b24[18] << 16 | (uint32_t)b24[19] << 24;
	e->w1 = ((uint32_t)b10[2] | (uint32_t)b10[3] << 8 | (uint32_t)b10[4] << 16 | (uint32_t)b10[5] << 24) & 0x7FFFFFFF;
	e->w2 = ((uint32_t)b10[6] | (uint32_t)b10[7] << 8 | (uint32_t)b10[8] << 16 | (uint32_t)b10[9] << 24) & 0x3FFFFFFF;
	if (extra) {
		char alt[1024];
		rd_raw(r, 8);
		rd_lp(r, alt, sizeof alt);
	}
}

// The source-validation checksum (rtptool SPEC §10): w = rotl8(w ^ c) within 30 bits.
static uint32_t checksum30(const uint8_t* p, uint64_t n)
{
	uint32_t w = 0;
	for (uint64_t i = 0; i < n; i++) {
		uint32_t x = w ^ p[i];
		w = ((x << 8) | (x >> 22)) & 0x3FFFFFFF;
	}
	return w;
}

// Case-insensitive path under root (backslashes allowed). Returns 1 when every part exists.
static int ci_path(const char* root, const char* rel, char* out, size_t outSize, int createDirs)
{
	snprintf(out, outSize, "%s", root);
	const char* p = rel;
	int exists = 1;
	while (*p) {
		while (*p == '\\' || *p == '/')
			p++;
		if (!*p)
			break;
		size_t n = 0;
		while (p[n] && p[n] != '\\' && p[n] != '/')
			n++;
		char part[512];
		if (n >= sizeof part)
			n = sizeof part - 1;
		memcpy(part, p, n);
		part[n] = 0;
		p += n;
		int last = *p == 0;
		if (strcmp(part, ".") == 0 || strcmp(part, "..") == 0)
			continue;
		const char* use = part;
		char found[512];
		int hit = 0;
		DIR* dir = exists ? opendir(out) : NULL;
		if (dir) {
			struct dirent* de;
			while ((de = readdir(dir))) {
				if (strcasecmp(de->d_name, part) == 0) {
					snprintf(found, sizeof found, "%s", de->d_name);
					use = found;
					hit = 1;
					break;
				}
			}
			closedir(dir);
		}
		if (!hit)
			exists = 0;
		size_t len = strlen(out);
		snprintf(out + len, outSize - len, "/%s", use);
		if (!hit && !last && createDirs)
			mkdir(out, 0755);
	}
	return exists;
}

static int skip_windows_file(const char* name)
{
	const char* dot = strrchr(name, '.');
	if (!dot)
		return 0;
	return strcasecmp(dot, ".exe") == 0 || strcasecmp(dot, ".dll") == 0 || strcasecmp(dot, ".ocx") == 0 ||
	       strcasecmp(dot, ".sys") == 0;
}

static int skip_path(const char* rel)
{
	return strncasecmp(rel, "pb\\", 3) == 0 || strncasecmp(rel, "pb/", 3) == 0;
}

typedef struct {
	void* p;
	size_t size;
} Map;

// Opens a file to read: a path, or "fd:N" for a descriptor the caller holds (Android's picked documents,
// which this process may not open by path). The descriptor is duplicated, so it can be closed.
int rtp_open_read(const char* path)
{
	if (strncmp(path, "fd:", 3) == 0)
		return fcntl(atoi(path + 3), F_DUPFD_CLOEXEC, 0);
	return open(path, O_RDONLY | O_CLOEXEC);
}

static int map_file(const char* path, Map* m)
{
	m->p = NULL;
	m->size = 0;
	int fd = open(path, O_RDONLY);
	if (fd < 0)
		return 0;
	struct stat st;
	if (fstat(fd, &st) != 0) {
		close(fd);
		return 0;
	}
	m->size = (size_t)st.st_size;
	if (m->size) {
		m->p = mmap(NULL, m->size, PROT_READ, MAP_PRIVATE, fd, 0);
		if (m->p == MAP_FAILED) {
			m->p = NULL;
			close(fd);
			return 0;
		}
	}
	close(fd);
	return 1;
}

static void unmap(Map* m)
{
	if (m->p)
		munmap(m->p, m->size);
	m->p = NULL;
}

// Maps `size` bytes at `offset` of a file (the .rtp files sit inside the update's exe).
static const uint8_t* map_region(const char* path, uint64_t offset, uint64_t size, Map* m)
{
	m->p = NULL;
	m->size = 0;
	int fd = rtp_open_read(path);
	if (fd < 0)
		return NULL;
	long page = sysconf(_SC_PAGESIZE);
	uint64_t start = offset - offset % (uint64_t)page;
	m->size = (size_t)(size + (offset - start));
	m->p = mmap(NULL, m->size, PROT_READ, MAP_PRIVATE, fd, (off_t)start);
	close(fd);
	if (m->p == MAP_FAILED) {
		m->p = NULL;
		return NULL;
	}
	return (const uint8_t*)m->p + (offset - start);
}

// Runs one record's program into `outPath` (via a temporary file and a rename).
static int write_result(const char* outPath, const uint8_t* src, uint64_t srcSize, uint64_t dstSize, const uint8_t* payload,
	size_t payloadLen, int64_t srcCount)
{
	char tmp[4200];
	snprintf(tmp, sizeof tmp, "%s.rtp-tmp", outPath);
	int fd = open(tmp, O_RDWR | O_CREAT | O_TRUNC, 0644);
	if (fd < 0)
		return 0;
	uint8_t* out = NULL;
	if (dstSize) {
		if (ftruncate(fd, (off_t)dstSize) != 0) {
			close(fd);
			unlink(tmp);
			return 0;
		}
		out = mmap(NULL, dstSize, PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0);
		if (out == MAP_FAILED) {
			close(fd);
			unlink(tmp);
			return 0;
		}
	}
	Stream* s = malloc(sizeof *s);
	int ok = s && stream_init(s, payload, payloadLen);
	if (ok && !src) {
		// a new file: the decompressed stream is the file itself
		uint64_t i = 0;
		uint8_t v;
		while (i < dstSize && stream_byte(s, &v))
			out[i++] = v;
		ok = i == dstSize;
	} else if (ok) {
		Bufs b = {src, srcSize, out, dstSize};
		ok = run_program(s, &b, srcCount);
	}
	if (s) {
		stream_free(s);
		free(s);
	}
	if (out)
		munmap(out, dstSize);
	close(fd);
	if (!ok || rename(tmp, outPath) != 0) {
		unlink(tmp);
		return 0;
	}
	return 1;
}

int rtp_apply(const char* file, unsigned long long offset, unsigned long long size, const char* patchPath, const char* gameRoot, RtpStats* stats)
{
	Map pm;
	const uint8_t* data = map_region(file, offset, size, &pm);
	if (!data || size < 40) {
		logf_("rtpatch: cannot read %s", patchPath);
		return 0;
	}
	Rd r = {data, (size_t)size, 0, 0};
	const uint8_t* magic = rd_raw(&r, 2);
	if (!magic || magic[0] != 'K' || magic[1] != '*') {
		logf_("rtpatch: %s is not an RTPatch file", patchPath);
		unmap(&pm);
		return 0;
	}
	uint16_t version = rd_u16(&r);
	uint16_t flags = rd_u16(&r);
	uint32_t ext = flags & 0x8000 ? rd_u32(&r) : 0;
	uint16_t defOptions = rd_u16(&r);
	rd_u32(&r); // payload size
	rd_u32(&r); // reserved
	if (version >= 0x2bc)
		rd_u32(&r); // version 7: one more word
	rd_u16(&r); // default attributes
	rd_u16(&r);
	uint16_t cmd = rd_u16(&r);
	if (cmd & 4)
		rd_u32(&r); // combine id (version 7: the record count)
	rd_u32(&r);
	int extra = (ext >> 16) & 1;
	if (flags & 0x200) {
		unsigned n = rd_u16(&r);
		char tmp[1024];
		for (unsigned i = 0; i < n && !r.error; i++)
			rd_lp(&r, tmp, sizeof tmp);
	}
	int failed = 0;
	while (!r.error && r.pos < r.size) {
		uint16_t h = rd_u16(&r);
		unsigned type = h >> 12;
		if (type == 1)
			break;
		uint16_t o = defOptions;
		if (h & 2)
			o = rd_u16(&r);
		char name[1024] = "";
		if (h & 4)
			rd_lp(&r, name, sizeof name);
		if (o & 0x100)
			rd_vli(&r); // directory index (the name holds the whole path)
		if (o & 0x80)
			rd_vli(&r);
		if (o & 0x40)
			rd_vli(&r);
		if (h & 0x80)
			rd_vli(&r);
		if (h & 0x100)
			rd_u16(&r);
		if ((h & 0x200) && type != 5) {
			char a[1024], b[1024];
			rd_lp(&r, a, sizeof a);
			rd_lp(&r, b, sizeof b);
		}
		if (type == 5) {
			rd_u32(&r);
			rd_u16(&r);
		}
		rd_raw(&r, 10);
		if (type == 5)
			continue;
		if (type == 3) { // no data: a file the patch expects to go away; kept
			int64_t n = rd_vli(&r);
			for (int64_t i = 0; i < n && !r.error; i++) {
				Entry e;
				rd_entry(&r, extra, &e);
			}
			stats->kept++;
			continue;
		}
		int64_t srcCount = 0;
		if (type == 4) {
			rd_u16(&r); // file_mod_flags
			srcCount = rd_vli(&r);
		}
		int64_t dstCount = rd_vli(&r);
		rd_u32(&r);
		uint32_t payloadLen = rd_u32(&r);
		Entry src[8] = {{0}}, dst[8] = {{0}};
		for (int64_t i = 0; i < srcCount && !r.error; i++) {
			Entry e;
			rd_entry(&r, extra, &e);
			if (i < 8)
				src[i] = e;
		}
		for (int64_t i = 0; i < dstCount && !r.error; i++) {
			Entry e;
			rd_entry(&r, extra, &e);
			if (i < 8)
				dst[i] = e;
		}
		const uint8_t* payload = rd_raw(&r, payloadLen);
		if (r.error)
			break;
		if (type != 2 && type != 4) {
			stats->skipped++;
			continue;
		}
		if (skip_windows_file(name) || skip_path(name)) {
			stats->skipped++;
			continue;
		}
		char path[4200];
		int exists = ci_path(gameRoot, name, path, sizeof path, type == 2);
		if (type == 4) {
			Map sm;
			if (!exists || !map_file(path, &sm)) {
				logf_("rtpatch: %s: %s missing, not patched", patchPath, name);
				stats->missing++;
				continue;
			}
			// the right source version? (an already patched file is skipped, so a re-run is harmless)
			int match = -1;
			for (int64_t i = 0; i < srcCount && i < 8; i++) {
				if (sm.size == src[i].size && checksum30(sm.p, sm.size) == src[i].w2) {
					match = (int)i;
					break;
				}
			}
			if (match < 0) {
				if (dstCount > 0 && sm.size == dst[0].size && checksum30(sm.p, sm.size) == dst[0].w2) {
					stats->already++;
				} else {
					logf_("rtpatch: %s: %s is not the version this patch expects (size %zu, want %u), not patched",
						patchPath, name, sm.size, src[0].size);
					stats->mismatch++;
				}
				unmap(&sm);
				continue;
			}
			int ok = write_result(path, sm.p, sm.size, dst[0].size, payload, payloadLen, srcCount);
			unmap(&sm);
			if (ok) {
				Map check;
				if (map_file(path, &check)) {
					if (checksum30(check.p, check.size) != dst[0].w2) {
						logf_("rtpatch: %s: %s patched, but its checksum differs", patchPath, name);
						stats->badResult++;
					}
					unmap(&check);
				}
				stats->modified++;
			} else {
				logf_("rtpatch: %s: %s could not be patched", patchPath, name);
				failed++;
			}
		} else { // type 2: a new file
			uint32_t size = dst[0].size;
			Map existing;
			if (exists && map_file(path, &existing)) {
				int same = existing.size == size && checksum30(existing.p, existing.size) == dst[0].w2;
				unmap(&existing);
				if (same) {
					stats->already++;
					continue;
				}
			}
			if (write_result(path, NULL, 0, size, payload, payloadLen, 0)) {
				Map check;
				if (map_file(path, &check)) {
					if (checksum30(check.p, check.size) != dst[0].w2) {
						logf_("rtpatch: %s: new %s has a different checksum", patchPath, name);
						stats->badResult++;
					}
					unmap(&check);
				}
				stats->added++;
			} else {
				logf_("rtpatch: %s: %s could not be written", patchPath, name);
				failed++;
			}
		}
		if (stats->progress)
			stats->progress(stats->progressUser, name);
	}
	if (r.error)
		logf_("rtpatch: %s is cut short", patchPath);
	unmap(&pm);
	return !r.error && failed == 0;
}
