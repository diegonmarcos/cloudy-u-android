/* #2490 the calls busybox links against that WASI has no answer for. */
#include <errno.h>
#include <grp.h>
#include <netdb.h>
#include <pwd.h>
#include <setjmp.h>
#include <stdarg.h>
#include <stdio.h>
#include <string.h>
#include <sys/wait.h>
#include <mntent.h>
#include <sys/statfs.h>
#include <syslog.h>
#include <termios.h>

/* WASI starts every program in "/": the shell says where it is */
__attribute__((constructor)) static void start_in_pwd(void) {
    const char *pwd = getenv("PWD");
    if (pwd) chdir(pwd);
}

#define NONE(type, name, args) type name args { errno = ENOSYS; return (type)-1; }
NONE(pid_t, fork, (void))
NONE(pid_t, vfork, (void))
NONE(int, execv, (const char *p, char *const a[]))
NONE(int, execve, (const char *p, char *const a[], char *const e[]))
NONE(int, execvp, (const char *p, char *const a[]))
NONE(pid_t, wait, (int *s))
NONE(pid_t, waitpid, (pid_t p, int *s, int o))
NONE(int, kill, (pid_t p, int s))
NONE(int, sigsuspend, (const sigset_t *s))
NONE(pid_t, setsid, (void))
NONE(int, setpgid, (pid_t a, pid_t b))
NONE(int, dup, (int f))
NONE(int, dup2, (int a, int b))
NONE(int, pipe, (int f[2]))
NONE(int, chown, (const char *p, uid_t u, gid_t g))
NONE(int, lchown, (const char *p, uid_t u, gid_t g))
NONE(int, fchown, (int f, uid_t u, gid_t g))
NONE(int, fchdir, (int f))
NONE(int, chroot, (const char *p))
NONE(pid_t, tcgetpgrp, (int f))
NONE(int, tcsetpgrp, (int f, pid_t p))
NONE(int, mkfifo, (const char *p, mode_t m))
NONE(int, mknod, (const char *p, mode_t m, dev_t d))
NONE(int, mkstemp, (char *t))
NONE(int, tcgetattr, (int f, struct termios *t))
NONE(int, tcsetattr, (int f, int a, const struct termios *t))
NONE(int, statfs, (const char *p, struct statfs *s))

NONE(int, pclose, (FILE *f))
NONE(int, clock_settime, (clockid_t c, const struct timespec *t))
FILE *popen(const char *command, const char *mode) { errno = ENOSYS; return NULL; }
uid_t getuid(void) { return 0; }
uid_t geteuid(void) { return 0; }
gid_t getgid(void) { return 0; }
gid_t getegid(void) { return 0; }
pid_t getppid(void) { return 1; }
pid_t getpgrp(void) { return 1; }
int getgroups(int n, gid_t g[]) { return 0; }
int setuid(uid_t u) { return 0; }
int setgid(gid_t g) { return 0; }
int seteuid(uid_t u) { return 0; }
int setegid(gid_t g) { return 0; }
unsigned alarm(unsigned s) { return 0; }
int nice(int n) { return 0; }
void sync(void) {}
mode_t umask(mode_t m) { return 022; }
char *ttyname(int f) { return NULL; }
int ttyname_r(int f, char *b, size_t n) { return ENOTTY; }
char *mkdtemp(char *t) { errno = ENOSYS; return NULL; }
char *mktemp(char *t) { return t; }
int tcflush(int f, int q) { return 0; }
speed_t cfgetispeed(const struct termios *t) { return 0; }
speed_t cfgetospeed(const struct termios *t) { return 0; }
int cfsetispeed(struct termios *t, speed_t s) { return 0; }
int cfsetospeed(struct termios *t, speed_t s) { return 0; }
void cfmakeraw(struct termios *t) {}
int sigaction(int s, const struct sigaction *a, struct sigaction *old) { if (old) memset(old, 0, sizeof *old); return 0; }
int sigemptyset(sigset_t *s) { memset(s, 0, sizeof *s); return 0; }
int sigfillset(sigset_t *s) { memset(s, -1, sizeof *s); return 0; }
int sigaddset(sigset_t *s, int n) { return 0; }
int sigdelset(sigset_t *s, int n) { return 0; }
int sigismember(const sigset_t *s, int n) { return 0; }
int sigprocmask(int h, const sigset_t *s, sigset_t *old) { return 0; }
_Noreturn void longjmp(jmp_buf env, int value) { exit(1); }

/* one user, root, at /home/web */
static struct passwd web = { "web", "x", 0, 0, "web", "/home/web", "/bin/sh" };
static struct group webs = { "web", "x", 0, NULL };
struct passwd *getpwnam(const char *n) { return strcmp(n, "web") ? NULL : &web; }
struct passwd *getpwuid(uid_t u) { return u ? NULL : &web; }
int getpwnam_r(const char *n, struct passwd *p, char *b, size_t l, struct passwd **r) { *r = NULL; if (!strcmp(n, "web")) { *p = web; *r = p; } return 0; }
int getpwuid_r(uid_t u, struct passwd *p, char *b, size_t l, struct passwd **r) { *r = NULL; if (!u) { *p = web; *r = p; } return 0; }
struct passwd *getpwent(void) { return NULL; }
void setpwent(void) {}
void endpwent(void) {}
struct group *getgrnam(const char *n) { return strcmp(n, "web") ? NULL : &webs; }
struct group *getgrgid(gid_t g) { return g ? NULL : &webs; }
int getgrnam_r(const char *n, struct group *g, char *b, size_t l, struct group **r) { *r = NULL; if (!strcmp(n, "web")) { *g = webs; *r = g; } return 0; }
int getgrgid_r(gid_t i, struct group *g, char *b, size_t l, struct group **r) { *r = NULL; if (!i) { *g = webs; *r = g; } return 0; }
struct group *getgrent(void) { return NULL; }
void setgrent(void) {}
void endgrent(void) {}
int getgrouplist(const char *u, gid_t g, gid_t *out, int *n) { *n = 0; return 0; }
int initgroups(const char *u, gid_t g) { return 0; }
int setgroups(size_t n, const gid_t *g) { return 0; }
void openlog(const char *i, int o, int f) {}
void syslog(int p, const char *f, ...) {}
void closelog(void) {}
FILE *setmntent(const char *f, const char *m) { return NULL; }
struct mntent *getmntent_r(FILE *f, struct mntent *m, char *b, int l) { return NULL; }
struct mntent *getmntent(FILE *f) { return NULL; }
int endmntent(FILE *f) { return 1; }
