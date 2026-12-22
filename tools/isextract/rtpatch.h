// RTPatch (.rtp) applier for Battlefield 2142's 1.50 update (see rtpatch.c).
#pragma once

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef void (*RtpLogFn)(void* user, const char* line);

typedef struct {
	int modified;  // files patched
	int added;     // new files written
	int already;   // files that were already the patched version
	int missing;   // files to patch that are not there (Windows programs we never unpacked, ...)
	int mismatch;  // files of another version than the patch expects
	int badResult; // results whose checksum differs from the patch's
	int skipped;   // records for Windows programs and PunkBuster
	int kept;      // files the patch lists to go away, kept
	void (*progress)(void* user, const char* file);
	void* progressUser;
} RtpStats;

void rtp_set_log(RtpLogFn fn, void* user);
// Opens a file to read: a path, or "fd:N" (a duplicate of descriptor N, which the caller keeps open).
int rtp_open_read(const char* path);
// Applies the .rtp data at [offset, offset + size) of `file` (named `label` in the log) to the game folder
// gameRoot in place. Returns 1 when no record failed.
int rtp_apply(const char* file, unsigned long long offset, unsigned long long size, const char* label,
	const char* gameRoot, RtpStats* stats);

#ifdef __cplusplus
}
#endif
