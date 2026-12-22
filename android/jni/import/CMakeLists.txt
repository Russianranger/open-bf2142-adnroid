# libbf2142import.so: the launcher's game data import (unshield + tools/isextract, see ../ImportJni.cpp).
cmake_minimum_required(VERSION 3.22)
project(bf2142import C CXX)

set(U ${UNSHIELD_SRC})
# unshield's configure step, done by hand: its config header and export macro
set(CFG ${CMAKE_CURRENT_BINARY_DIR}/cfg)
file(MAKE_DIRECTORY ${CFG}/lib)
file(WRITE ${CFG}/lib/unshield_config.h
	"#define HAVE_INTTYPES_H 1\n#define HAVE_STDBOOL_H 1\n#define HAVE_STDINT_H 1\n#define HAVE_STDLIB_H 1\n"
	"#define HAVE_STRINGS_H 1\n#define HAVE_STRING_H 1\n#define HAVE_SYS_STAT_H 1\n#define HAVE_SYS_TYPES_H 1\n"
	"#define HAVE_UNISTD_H 1\n#define HAVE_FNMATCH 1\n#define USE_OUR_OWN_MD5 1\n#define SIZE_FORMAT \"zi\"\n"
	"#define PACKAGE \"unshield\"\n#define VERSION \"1.6\"\n")
file(WRITE ${CFG}/libunshield_export.h "#pragma once\n#define UNSHIELD_API\n")
file(GLOB UNSHIELD_SOURCES ${U}/lib/*.c)
add_library(bf2142import SHARED ${CMAKE_CURRENT_SOURCE_DIR}/../ImportJni.cpp ${ISX_SRC}/isextract.c ${ISX_SRC}/rtpatch.c
	${UNSHIELD_SOURCES} ${U}/lib/md5/md5c.c)
target_include_directories(bf2142import PRIVATE ${CFG} ${U} ${U}/lib ${U}/lib/md5 ${ISX_SRC})
target_compile_definitions(bf2142import PRIVATE HAVE_CONFIG_H _FILE_OFFSET_BITS=64)
target_link_libraries(bf2142import PRIVATE z log)
