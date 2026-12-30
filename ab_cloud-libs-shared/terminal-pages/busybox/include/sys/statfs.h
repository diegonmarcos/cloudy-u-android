#pragma once
#include <sys/statvfs.h>
struct statfs { long f_type, f_bsize, f_blocks, f_bfree, f_bavail, f_files, f_ffree, f_fsid, f_namelen, f_frsize; };
int statfs(const char *, struct statfs *);
