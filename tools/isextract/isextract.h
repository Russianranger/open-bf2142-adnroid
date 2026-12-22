// OpenBF2142 game data import from the retail InstallShield installer (see isextract.c).
#pragma once

#ifdef __cplusplus
extern "C" {
#endif

enum {
	ISX_OK = 0,
	ISX_NO_INSTALLER = 1, // no Setup/data1.hdr + data2.cab found
	ISX_BAD_CABINET = 2,  // a cabinet could not be read
	ISX_WRITE_FAILED = 3, // files could not be written (space?)
	ISX_NO_PATCH = 4,     // base game unpacked, but no BF2142_Patch_1.51.exe beside it
};

typedef void (*IsxLogFn)(void* user, const char* line);
typedef void (*IsxProgressFn)(void* user, const char* part, int done, int total, const char* file);

typedef struct {
	int list;   // 1: list the file groups only, 2: and every file
	int movies; // unpack the English movies too
	IsxProgressFn progress;
	void* progressUser;
} IsxOptions;

void isx_set_log(IsxLogFn fn, void* user);
// Finds the base game's cabinets and the 1.51 patch under `source` and unpacks both into `outRoot`.
int isx_import(const char* source, const char* outRoot, const IsxOptions* opt);
// The same with the installer's files given by name (data1.hdr, data1.cab, data2.cab, BF2142_Update_1.50.exe,
// BF2142_Patch_1.51.exe) and a path each can be read at (on Android: /proc/self/fd/N of a picked document).
int isx_import_files(const char* const* names, const char* const* paths, int count, const char* outRoot,
	const IsxOptions* opt);

#ifdef __cplusplus
}
#endif
