// OpenBF2142 game data import: unpacks the user's own Battlefield 2142 installer without running it.
//
// The retail DVD's Setup/ folder holds InstallShield 10.5 cabinets (data1.hdr + data1.cab, data2.cab).
// The patch BF2142_Patch_1.51.exe is an InstallShield "Setup Player" self-extracting exe: its PE image
// is followed by entries "name\0path\0version\0size\0" + data, among them the same kind of cabinet set.
// Both are read with unshield (MIT); the patch's cabinets are read in place through unshield's I/O
// callbacks, so nothing is copied out first.
//
// Each file group in the cabinet header names its install folder (<TARGETDIR>\mods\bf2142 ...): files are
// written there under the output game folder. Windows programs (.exe, .dll, ...), other languages' movies,
// PunkBuster, DirectX and the installer's own support files are left out.
//
// Used by the PC tool (main below) and by the Android launcher (JNI, android/jni).
#include "isextract.h"
#include "rtpatch.h"

#include "libunshield.h"
#include "internal.h"

#include <ctype.h>
#include <dirent.h>
#include <errno.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <unistd.h>
#include <fcntl.h>

// ---- logging / progress -------------------------------------------------------------------------

static IsxLogFn g_log;
static void* g_logUser;

void isx_set_log(IsxLogFn fn, void* user)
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

// ---- self-extracting exe entries ----------------------------------------------------------------

typedef struct {
	char name[260];
	uint64_t offset;
	uint64_t size;
	char path[512]; // the entry's own file (the base game's cabinets); empty: inside the archive's exe
} SfxEntry;

typedef struct {
	char path[4096];
	SfxEntry entries[64];
	int count;
} SfxArchive;

static uint64_t pe_image_end(int fd)
{
	unsigned char d[4096];
	if (pread(fd, d, sizeof d, 0) != (ssize_t)sizeof d)
		return 0;
	if (d[0] != 'M' || d[1] != 'Z')
		return 0;
	uint32_t pe = d[0x3c] | d[0x3d] << 8 | d[0x3e] << 16 | (uint32_t)d[0x3f] << 24;
	if (pe + 24 > sizeof d || memcmp(d + pe, "PE\0\0", 4) != 0)
		return 0;
	unsigned nsec = d[pe + 6] | d[pe + 7] << 8;
	unsigned opt = d[pe + 20] | d[pe + 21] << 8;
	uint64_t end = 0;
	for (unsigned i = 0; i < nsec; i++) {
		size_t s = pe + 24 + opt + 40 * i;
		if (s + 40 > sizeof d)
			return 0;
		uint32_t rawSize = d[s + 16] | d[s + 17] << 8 | d[s + 18] << 16 | (uint32_t)d[s + 19] << 24;
		uint32_t rawPtr = d[s + 20] | d[s + 21] << 8 | d[s + 22] << 16 | (uint32_t)d[s + 23] << 24;
		if (rawPtr + (uint64_t)rawSize > end)
			end = rawPtr + (uint64_t)rawSize;
	}
	return end;
}

// Reads the entries appended to an InstallShield Setup Player exe. Returns 0 when it is not one.
static int sfx_open(SfxArchive* a, const char* path)
{
	memset(a, 0, sizeof *a);
	snprintf(a->path, sizeof a->path, "%s", path);
	int fd = rtp_open_read(path);
	if (fd < 0)
		return 0;
	uint64_t off = pe_image_end(fd);
	struct stat sb;
	uint64_t total = fstat(fd, &sb) == 0 ? (uint64_t)sb.st_size : 0;
	while (off && off < total && a->count < 64) {
		char head[1024];
		ssize_t got = pread(fd, head, sizeof head, (off_t)off);
		if (got <= 0)
			break;
		size_t n = (size_t)got;
		// name, path, version, decimal size: four strings
		const char* fields[4];
		size_t pos = 0;
		int k;
		for (k = 0; k < 4; k++) {
			fields[k] = head + pos;
			const char* z = memchr(head + pos, 0, n - pos);
			if (!z)
				break;
			pos = (size_t)(z - head) + 1;
		}
		if (k < 4)
			break;
		char* endp;
		unsigned long long size = strtoull(fields[3], &endp, 10);
		if (*endp || size == 0 || off + pos + size > total)
			break;
		SfxEntry* e = &a->entries[a->count++];
		snprintf(e->name, sizeof e->name, "%s", fields[0]);
		e->offset = off + pos;
		e->size = size;
		off += pos + size;
	}
	close(fd);
	return a->count > 0;
}

static const SfxEntry* sfx_find(const SfxArchive* a, const char* name)
{
	for (int i = 0; i < a->count; i++)
		if (strcasecmp(a->entries[i].name, name) == 0)
			return &a->entries[i];
	return NULL;
}

// unshield I/O callbacks reading the cabinet files out of the exe (or from their own files: the base game's)
typedef struct {
	FILE* f;   // a plain file (raw)
	int fd;    // an archive entry: read with pread at base + pos
	uint64_t base;
	uint64_t size;
	uint64_t pos;
	int raw; // a plain file outside the exe
} SfxFile;

static const char* base_name(const char* p)
{
	const char* s = strrchr(p, '/');
	const char* b = strrchr(p, '\\');
	if (b > s)
		s = b;
	return s ? s + 1 : p;
}

static void* sfx_fopen(const char* filename, const char* modes, void* user)
{
	const SfxArchive* a = user;
	const SfxEntry* e = strchr(modes, 'w') ? NULL : sfx_find(a, base_name(filename));
	if (!e) {
		// anything else (the extracted files unshield writes) is a plain file
		FILE* f = fopen(filename, modes);
		if (!f)
			return NULL;
		SfxFile* h = calloc(1, sizeof *h);
		h->f = f;
		h->fd = -1;
		h->raw = 1;
		return h;
	}
	SfxFile* h = calloc(1, sizeof *h);
	h->fd = rtp_open_read(e->path[0] ? e->path : a->path);
	if (h->fd < 0) {
		free(h);
		return NULL;
	}
	h->base = e->offset;
	h->size = e->size;
	return h;
}

static int sfx_fseek(void* file, long int offset, int whence, void* user)
{
	SfxFile* h = file;
	(void)user;
	if (h->raw)
		return fseeko(h->f, (off_t)offset, whence);
	int64_t p = whence == SEEK_SET ? offset : whence == SEEK_CUR ? (int64_t)h->pos + offset : (int64_t)h->size + offset;
	if (p < 0)
		return -1;
	h->pos = (uint64_t)p;
	return 0;
}

static long int sfx_ftell(void* file, void* user)
{
	SfxFile* h = file;
	(void)user;
	if (h->raw)
		return (long int)ftello(h->f);
	return (long int)h->pos;
}

static size_t sfx_fread(void* ptr, size_t size, size_t n, void* file, void* user)
{
	SfxFile* h = file;
	(void)user;
	if (h->raw)
		return fread(ptr, size, n, h->f);
	if (size == 0 || h->pos >= h->size)
		return 0;
	uint64_t want = (uint64_t)size * n;
	if (want > h->size - h->pos)
		want = h->size - h->pos;
	size_t got = 0;
	while (got < want) {
		ssize_t r = pread(h->fd, (char*)ptr + got, (size_t)(want - got), (off_t)(h->base + h->pos + got));
		if (r <= 0)
			break;
		got += (size_t)r;
	}
	h->pos += got;
	return got / size;
}

static size_t sfx_fwrite(const void* ptr, size_t size, size_t n, void* file, void* user)
{
	SfxFile* h = file;
	(void)user;
	return h->raw ? fwrite(ptr, size, n, h->f) : 0;
}

static int sfx_fclose(void* file, void* user)
{
	SfxFile* h = file;
	(void)user;
	if (h->raw)
		fclose(h->f);
	else
		close(h->fd);
	free(h);
	return 0;
}

static void* sfx_opendir(const char* name, void* user)
{
	(void)name; (void)user;
	return NULL;
}
static int sfx_closedir(void* dir, void* user)
{
	(void)dir; (void)user;
	return 0;
}
static struct dirent* sfx_readdir(void* dir, void* user)
{
	(void)dir; (void)user;
	return NULL;
}

static const UnshieldIoCallbacks kSfxIo = {
	sfx_fopen, sfx_fseek, sfx_ftell, sfx_fread, sfx_fwrite, sfx_fclose, sfx_opendir, sfx_closedir, sfx_readdir,
};

// ---- file group target folders ------------------------------------------------------------------

// The install folder of every file group, read from the cabinet header: the file group descriptor's
// string at +0x3a (IS 6 and later; IS 10.5 here). Groups are in unshield's order.
static char** group_targets(Unshield* u, int* countOut)
{
	Header* h = u->header_list;
	int count = h->file_group_count;
	char** out = calloc((size_t)count + 1, sizeof *out);
	int idx = 0;
	for (int i = 0; i < MAX_FILE_GROUP_COUNT && idx < count; i++) {
		uint32_t next = h->cab.file_group_offsets[i];
		while (next && idx < count) {
			uint8_t* p = unshield_header_get_buffer(h, next);
			uint32_t desc = READ_UINT32(p + 4);
			next = READ_UINT32(p + 8);
			const char* target = "";
			if (h->major_version > 5) {
				uint8_t* d = unshield_header_get_buffer(h, desc);
				uint32_t s = READ_UINT32(d + 0x3a);
				if (s && s < h->size - h->common.cab_descriptor_offset)
					target = unshield_header_get_string(h, s);
			}
			out[idx++] = strdup(target ? target : "");
		}
	}
	*countOut = idx;
	return out;
}

// ---- output paths -------------------------------------------------------------------------------

static int mkdir_p(const char* path)
{
	char tmp[4096];
	snprintf(tmp, sizeof tmp, "%s", path);
	for (char* p = tmp + 1; *p; p++) {
		if (*p == '/') {
			*p = 0;
			if (mkdir(tmp, 0755) != 0 && errno != EEXIST)
				return -1;
			*p = '/';
		}
	}
	if (mkdir(tmp, 0755) != 0 && errno != EEXIST)
		return -1;
	return 0;
}

// Joins `rel` (backslashes allowed) under `root`, reusing an existing entry whose name differs only in
// case: the patch writes "levels" where the base game wrote "Levels", and on Linux/Android the two
// would otherwise be separate folders with the older files winning.
static void ci_join(const char* root, const char* rel, char* out, size_t outSize)
{
	snprintf(out, outSize, "%s", root);
	char part[512];
	const char* p = rel;
	while (*p) {
		while (*p == '\\' || *p == '/')
			p++;
		if (!*p)
			break;
		size_t n = 0;
		while (p[n] && p[n] != '\\' && p[n] != '/')
			n++;
		if (n >= sizeof part)
			n = sizeof part - 1;
		memcpy(part, p, n);
		part[n] = 0;
		p += n;
		if (strcmp(part, ".") == 0 || strcmp(part, "..") == 0)
			continue; // never leave the output folder
		const char* use = part;
		char found[512];
		DIR* dir = opendir(out);
		if (dir) {
			struct dirent* de;
			while ((de = readdir(dir))) {
				if (strcasecmp(de->d_name, part) == 0) {
					snprintf(found, sizeof found, "%s", de->d_name);
					use = found;
					break;
				}
			}
			closedir(dir);
		}
		size_t len = strlen(out);
		snprintf(out + len, outSize - len, "/%s", use);
	}
}

// ---- what to extract ----------------------------------------------------------------------------

static const char* const kOtherLanguages[] = {
	"Russian", "Chinese", "Czech", "Polish", "Italian", "Danish", "Dutch", "Finnish", "Spanish", "Swedish",
	"Japanese", "French", "Korean", "German", "Norwegian", "Hungarian", "Portuguese", "Taiwan", NULL,
};

static int contains_ci(const char* s, const char* needle)
{
	size_t n = strlen(needle);
	for (; *s; s++)
		if (strncasecmp(s, needle, n) == 0)
			return 1;
	return 0;
}

static int skip_group(const char* name, const char* target, int movies)
{
	if (!target[0] || strncasecmp(target, "<TARGETDIR>", 11) != 0)
		return 1; // the installer's own files (<SUPPORTDIR>, <DISK1TARGET>, <ENGINEDIR>, ...)
	static const char* const kSkip[] = {
		"Support", "EditorSFX", "FireWall", "easyinfo", "DirectX", "eReg", "PunkBuster", "new-cdkey",
		"Shortcuts", "SafeDisc", "Redist", "EA Help", "BF2 executable", "RendDX9", "Uninstall", NULL,
	};
	for (int i = 0; kSkip[i]; i++)
		if (contains_ci(name, kSkip[i]))
			return 1;
	for (int i = 0; kOtherLanguages[i]; i++)
		if (contains_ci(name, kOtherLanguages[i]))
			return 1;
	if (!movies && (contains_ci(name, "Movie") || contains_ci(name, "Tutorial")))
		return 1;
	if (strcasecmp(target, "<TARGETDIR>\\pb") == 0 || strncasecmp(target, "<TARGETDIR>\\pb\\", 15) == 0)
		return 1; // PunkBuster (Windows only)
	return 0;
}

static int skip_file(const char* name)
{
	const char* dot = strrchr(name, '.');
	if (!dot)
		return 0;
	static const char* const kExt[] = {".exe", ".dll", ".ocx", ".sys", ".msi", ".cpl", ".scr", ".com", ".bat", ".cmd", NULL};
	for (int i = 0; kExt[i]; i++)
		if (strcasecmp(dot, kExt[i]) == 0)
			return 1;
	return 0;
}

// ---- extraction ---------------------------------------------------------------------------------

typedef struct {
	int files;
	uint64_t bytes;
	int failed;
} Stats;

static int extract_cab(Unshield* u, const char* label, const char* outRoot, const IsxOptions* opt, Stats* st)
{
	int groupCount = 0;
	char** targets = group_targets(u, &groupCount);
	int total = 0;
	for (int g = 0; g < groupCount; g++) {
		UnshieldFileGroup* fg = unshield_file_group_get(u, g);
		if (fg && !skip_group(fg->name, targets[g], opt->movies))
			total += fg->last_file - fg->first_file + 1;
	}
	logf_("%s: %d file groups, %d files to unpack", label, groupCount, total);
	int done = 0;
	for (int g = 0; g < groupCount; g++) {
		UnshieldFileGroup* fg = unshield_file_group_get(u, g);
		if (!fg)
			continue;
		int skip = skip_group(fg->name, targets[g], opt->movies);
		if (opt->list) {
			printf("%s group \"%s\" -> %s (%d files)%s\n", label, fg->name, targets[g],
				fg->last_file - fg->first_file + 1, skip ? " [skipped]" : "");
		}
		if (skip)
			continue;
		// "<TARGETDIR>\mods\bf2142" -> "mods\bf2142"
		const char* sub = targets[g] + 11;
		for (int i = fg->first_file; i <= fg->last_file; i++) {
			if (!unshield_file_is_valid(u, i))
				continue;
			const char* fname = unshield_file_name(u, i);
			if (!fname || skip_file(fname))
				continue;
			int dirIndex = unshield_file_directory(u, i);
			const char* dir = dirIndex >= 0 ? unshield_directory_name(u, dirIndex) : "";
			char rel[2048];
			snprintf(rel, sizeof rel, "%s\\%s\\%s", sub, dir ? dir : "", fname);
			if (opt->list) {
				if (opt->list > 1)
					printf("  %s (%zu)\n", rel, unshield_file_size(u, i));
				continue;
			}
			char path[4096];
			ci_join(outRoot, rel, path, sizeof path);
			char* slash = strrchr(path, '/');
			if (slash) {
				*slash = 0;
				mkdir_p(path);
				*slash = '/';
			}
			if (!unshield_file_save(u, i, path)) {
				logf_("failed: %s", rel);
				st->failed++;
				unlink(path);
				continue;
			}
			st->files++;
			st->bytes += unshield_file_size(u, i);
			done++;
			if (opt->progress)
				opt->progress(opt->progressUser, label, done, total, rel);
		}
	}
	for (int g = 0; g < groupCount; g++)
		free(targets[g]);
	free(targets);
	return 1;
}

// ---- finding the installer parts ----------------------------------------------------------------

typedef struct {
	SfxArchive base;      // data1.hdr, data1.cab, data2.cab (Setup/)
	char updateExe[4096]; // BF2142_Update_1.50.exe
	char patchExe[4096];  // BF2142_Patch_1.51.exe
} Parts;

static uint64_t file_size(const char* path)
{
	int fd = rtp_open_read(path);
	if (fd < 0)
		return 0;
	struct stat sb;
	uint64_t size = fstat(fd, &sb) == 0 ? (uint64_t)sb.st_size : 0;
	close(fd);
	return size;
}

// Sorts the files the player chose: the base game's cabinets (by name) and the two patch exes.
static void classify(const char* name, const char* path, Parts* parts)
{
	if (strcasecmp(name, "data1.hdr") == 0 || strcasecmp(name, "data1.cab") == 0 || strcasecmp(name, "data2.cab") == 0) {
		if (parts->base.count < 3 && !sfx_find(&parts->base, name)) {
			SfxEntry* e = &parts->base.entries[parts->base.count++];
			snprintf(e->name, sizeof e->name, "%s", name);
			snprintf(e->path, sizeof e->path, "%s", path);
			e->offset = 0;
			e->size = file_size(path);
		}
	} else if (contains_ci(name, "1.51") && contains_ci(name, ".exe") && contains_ci(name, "patch")) {
		snprintf(parts->patchExe, sizeof parts->patchExe, "%s", path);
	} else if (contains_ci(name, "1.50") && contains_ci(name, ".exe") && contains_ci(name, "update")) {
		snprintf(parts->updateExe, sizeof parts->updateExe, "%s", path);
	}
}

static void find_parts(const char* dir, int depth, Parts* parts)
{
	if (depth > 4)
		return;
	DIR* d = opendir(dir);
	if (!d)
		return;
	struct dirent* de;
	while ((de = readdir(d))) {
		if (de->d_name[0] == '.')
			continue;
		char path[4096];
		snprintf(path, sizeof path, "%s/%s", dir, de->d_name);
		struct stat sb;
		if (stat(path, &sb) != 0)
			continue;
		if (S_ISDIR(sb.st_mode))
			find_parts(path, depth + 1, parts);
		else
			classify(de->d_name, path, parts);
	}
	closedir(d);
}

static int import_parts(Parts* parts, const char* outRoot, const IsxOptions* opt);

int isx_import(const char* source, const char* outRoot, const IsxOptions* opt)
{
	Parts* parts = calloc(1, sizeof *parts);
	find_parts(source, 0, parts);
	int r = import_parts(parts, outRoot, opt);
	free(parts);
	return r;
}

int isx_import_files(const char* const* names, const char* const* paths, int count, const char* outRoot, const IsxOptions* opt)
{
	Parts* parts = calloc(1, sizeof *parts);
	for (int i = 0; i < count; i++)
		classify(names[i], paths[i], parts);
	int r = import_parts(parts, outRoot, opt);
	free(parts);
	return r;
}

static int import_parts(Parts* parts_, const char* outRoot, const IsxOptions* opt)
{
	Parts parts = *parts_;
	const SfxEntry* hdr = sfx_find(&parts.base, "data1.hdr");
	const SfxEntry* cab2 = sfx_find(&parts.base, "data2.cab");
	if (!hdr || !cab2 || !sfx_find(&parts.base, "data1.cab") || cab2->size < 1000000000ULL) {
		logf_("no Battlefield 2142 installer found (Setup/data1.hdr, data1.cab and data2.cab of several GB)");
		return ISX_NO_INSTALLER;
	}
	logf_("base game: %s", hdr->path);
	logf_("update 1.50: %s", parts.updateExe[0] ? parts.updateExe : "(not found)");
	logf_("patch 1.51: %s", parts.patchExe[0] ? parts.patchExe : "(not found)");
	if (!opt->list && mkdir_p(outRoot) != 0) {
		logf_("cannot create %s: %s", outRoot, strerror(errno));
		return ISX_WRITE_FAILED;
	}
	Stats st = {0};
	Unshield* u = unshield_open2("data1.hdr", &kSfxIo, &parts_->base);
	if (!u) {
		logf_("cannot read %s", hdr->path);
		return ISX_BAD_CABINET;
	}
	extract_cab(u, "base", outRoot, opt, &st);
	unshield_close(u);

	int result = ISX_OK;
	if (parts.updateExe[0]) {
		// 1.50: its own cabinets (a few new files), then the RTPatch chain 1.0 -> 1.05 -> ... -> 1.40 -> 1.50
		SfxArchive* a = calloc(1, sizeof *a);
		if (sfx_open(a, parts.updateExe)) {
			if (sfx_find(a, "data1.hdr")) {
				u = unshield_open2("data1.hdr", &kSfxIo, a);
				if (u) {
					extract_cab(u, "update", outRoot, opt, &st);
					unshield_close(u);
				}
			}
			static const char* const kChain[] = {
				"patch_1_05.rtp", "patch_1_06.rtp", "patch_1_10.rtp", "patch_1_20.rtp", "patch_1_25.rtp",
				"patch_1_40.rtp", "PATCH.RTP", NULL,
			};
			for (int i = 0; kChain[i] && !opt->list; i++) {
				const SfxEntry* e = sfx_find(a, kChain[i]);
				if (!e) {
					logf_("update: %s not found in %s", kChain[i], parts.updateExe);
					result = ISX_BAD_CABINET;
					continue;
				}
				RtpStats rs;
				memset(&rs, 0, sizeof rs);
				if (opt->progress)
					opt->progress(opt->progressUser, kChain[i], i, 7, kChain[i]);
				int ok = rtp_apply(a->path, e->offset, e->size, kChain[i], outRoot, &rs);
				logf_("update %s: %d patched, %d new, %d already done, %d missing, %d other version, %d bad, %d skipped",
					kChain[i], rs.modified, rs.added, rs.already, rs.missing, rs.mismatch, rs.badResult, rs.skipped);
				if (!ok || rs.badResult)
					result = ISX_BAD_CABINET;
			}
		} else {
			logf_("%s is not an InstallShield self-extracting exe", parts.updateExe);
			result = ISX_BAD_CABINET;
		}
		free(a);
	} else {
		logf_("update 1.50: not found (BF2142_Update_1.50.exe); Northern Strike and the 1.50 changes will be missing");
		result = ISX_NO_PATCH;
	}
	if (parts.patchExe[0]) {
		SfxArchive* a = calloc(1, sizeof *a);
		if (sfx_open(a, parts.patchExe) && sfx_find(a, "data1.hdr")) {
			u = unshield_open2("data1.hdr", &kSfxIo, a);
			if (u) {
				extract_cab(u, "patch", outRoot, opt, &st);
				unshield_close(u);
			} else {
				logf_("cannot read the cabinets in %s", parts.patchExe);
				result = ISX_BAD_CABINET;
			}
		} else {
			logf_("%s is not an InstallShield self-extracting exe", parts.patchExe);
			result = ISX_BAD_CABINET;
		}
		free(a);
	} else {
		result = ISX_NO_PATCH;
	}
	(void)0;
	if (!opt->list)
		logf_("unpacked %d files, %.1f MB, %d failed", st.files, st.bytes / 1048576.0, st.failed);
	if (st.failed)
		return ISX_WRITE_FAILED;
	return result;
}

#ifdef ISX_MAIN
static void progress(void* user, const char* label, int done, int total, const char* file)
{
	(void)user; (void)file;
	if (done % 200 == 0 || done == total)
		fprintf(stderr, "%s: %d/%d\n", label, done, total);
}

int main(int argc, char** argv)
{
	IsxOptions opt = {0};
	int viaFd = 0;
	const char* src = NULL;
	const char* out = NULL;
	for (int i = 1; i < argc; i++) {
		if (strcmp(argv[i], "--list") == 0)
			opt.list = 1;
		else if (strcmp(argv[i], "--list-files") == 0)
			opt.list = 2;
		else if (strcmp(argv[i], "--movies") == 0)
			opt.movies = 1;
		else if (strcmp(argv[i], "--via-fd") == 0)
			viaFd = 1;
		else if (!src)
			src = argv[i];
		else
			out = argv[i];
	}
	if (viaFd && src && out) {
		// the Android path: the installer's files as open descriptors ("fd:N")
		Parts* parts = calloc(1, sizeof *parts);
		find_parts(src, 0, parts);
		const char* names[5];
		char paths[5][32];
		const char* pathList[5];
		int n = 0;
		for (int i = 0; i < parts->base.count && n < 5; i++, n++) {
			names[n] = parts->base.entries[i].name;
			snprintf(paths[n], sizeof paths[n], "fd:%d", open(parts->base.entries[i].path, O_RDONLY));
		}
		if (parts->updateExe[0]) {
			names[n] = "BF2142_Update_1.50.exe";
			snprintf(paths[n++], sizeof paths[0], "fd:%d", open(parts->updateExe, O_RDONLY));
		}
		if (parts->patchExe[0]) {
			names[n] = "BF2142_Patch_1.51.exe";
			snprintf(paths[n++], sizeof paths[0], "fd:%d", open(parts->patchExe, O_RDONLY));
		}
		for (int i = 0; i < n; i++)
			pathList[i] = paths[i];
		opt.progress = progress;
		int r = isx_import_files(names, pathList, n, out, &opt);
		free(parts);
		return r == ISX_OK ? 0 : 1;
	}
	if (!src || (!out && !opt.list)) {
		fprintf(stderr, "usage: %s [--list|--list-files] [--movies] <installer folder> <game folder>\n", argv[0]);
		return 2;
	}
	opt.progress = progress;
	unshield_set_log_level(UNSHIELD_LOG_LEVEL_ERROR);
	int r = isx_import(src, out ? out : "", &opt);
	return r == ISX_OK ? 0 : r == ISX_NO_PATCH ? 3 : 1;
}
#endif
