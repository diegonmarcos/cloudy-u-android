/* #2490 no stack unwinding here: the one long jump busybox takes is on its way out, so it exits. */
#pragma once
typedef int jmp_buf[1];
typedef jmp_buf sigjmp_buf;
#define setjmp(env) ((void)(env), 0)
#define sigsetjmp(env, mask) ((void)(env), 0)
_Noreturn void longjmp(jmp_buf, int);
#define siglongjmp(env, value) longjmp(env, value)
