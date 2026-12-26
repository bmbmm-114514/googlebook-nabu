/*
 * gbos-ds-pty: Lightweight static ARM64 PTY bridge for Googlebook OS Terminal <-> Droidspaces
 *
 * Usage: gbos-ds-pty <cols> <rows> <container_name|__host__> [user]
 *
 * Stdin framing (from Java WebSocket server):
 *   0x00 <hi> <lo> <payload...>  : write payload bytes to PTY master
 *   0x01 <c_hi> <c_lo> <r_hi> <r_lo> : resize PTY (TIOCSWINSZ)
 *
 * Stdout: raw PTY master output stream.
 */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

#define DS_BIN "/data/local/Droidspaces/bin/droidspaces"

static int open_android_pty(int *master_out, int *slave_out, int cols, int rows) {
    int m = open("/dev/ptmx", O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (m < 0) return -1;

    int unlock = 0;
    if (ioctl(m, TIOCSPTLCK, &unlock) < 0) {
        close(m);
        return -1;
    }

    unsigned int ptn = 0;
    if (ioctl(m, TIOCGPTN, &ptn) < 0) {
        close(m);
        return -1;
    }

    char slave_path[64];
    snprintf(slave_path, sizeof(slave_path), "/dev/pts/%u", ptn);
    int s = open(slave_path, O_RDWR | O_NOCTTY);
    if (s < 0) {
        close(m);
        return -1;
    }

    struct winsize ws;
    memset(&ws, 0, sizeof(ws));
    ws.ws_col = (unsigned short)(cols > 10 ? cols : 80);
    ws.ws_row = (unsigned short)(rows > 4 ? rows : 24);
    ioctl(m, TIOCSWINSZ, &ws);

    *master_out = m;
    *slave_out = s;
    return 0;
}

static int read_exact(int fd, uint8_t *buf, size_t n) {
    size_t got = 0;
    while (got < n) {
        ssize_t r = read(fd, buf + got, n - got);
        if (r < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (r == 0) return 0;
        got += (size_t)r;
    }
    return 1;
}

static void write_all(int fd, const void *buf, size_t n) {
    const uint8_t *p = (const uint8_t *)buf;
    while (n > 0) {
        ssize_t w = write(fd, p, n);
        if (w < 0) {
            if (errno == EINTR) continue;
            break;
        }
        p += w;
        n -= (size_t)w;
    }
}

static int run_wait(char *const argv[]) {
    pid_t p = fork();
    if (p < 0) return -1;
    if (p == 0) {
        execv(argv[0], argv);
        _exit(127);
    }
    int status = 0;
    while (waitpid(p, &status, 0) < 0 && errno == EINTR) {}
    return (WIFEXITED(status) && WEXITSTATUS(status) == 0) ? 0 : -1;
}

static int container_is_running(const char *name) {
    char name_arg[256];
    snprintf(name_arg, sizeof(name_arg), "--name=%s", name);
    pid_t p = fork();
    if (p < 0) return 0;
    if (p == 0) {
        int devnull = open("/dev/null", O_WRONLY);
        if (devnull >= 0) {
            dup2(devnull, STDOUT_FILENO);
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        char *argv[] = { (char *)DS_BIN, name_arg, (char *)"pid", NULL };
        execv(DS_BIN, argv);
        _exit(127);
    }
    int status = 0;
    while (waitpid(p, &status, 0) < 0 && errno == EINTR) {}
    return WIFEXITED(status) && WEXITSTATUS(status) == 0;
}

static int container_detect_default_user(const char *name, char *out, size_t out_sz) {
    char name_arg[256];
    snprintf(name_arg, sizeof(name_arg), "--name=%s", name);
    int pfd[2];
    if (pipe(pfd) < 0) return 0;

    pid_t p = fork();
    if (p < 0) {
        close(pfd[0]);
        close(pfd[1]);
        return 0;
    }
    if (p == 0) {
        close(pfd[0]);
        dup2(pfd[1], STDOUT_FILENO);
        close(pfd[1]);
        int devnull = open("/dev/null", O_WRONLY);
        if (devnull >= 0) {
            dup2(devnull, STDERR_FILENO);
            close(devnull);
        }
        /* Dynamically pick the first real non-root user (UID 1000..64999) with a valid shell */
        const char *cmd = "awk -F: '$3>=1000 && $3<65000 && $7 !~ /(nologin|false)$/ {print $1; exit}' /etc/passwd";
        char *argv[] = { (char *)DS_BIN, name_arg, (char *)"run", (char *)"--",
                         (char *)"/bin/sh", (char *)"-c", (char *)cmd, NULL };
        execv(DS_BIN, argv);
        _exit(127);
    }
    close(pfd[1]);
    ssize_t n = read(pfd[0], out, out_sz - 1);
    close(pfd[0]);
    int status = 0;
    while (waitpid(p, &status, 0) < 0 && errno == EINTR) {}
    if (!WIFEXITED(status) || WEXITSTATUS(status) != 0 || n <= 0)
        return 0;
    out[n] = '\0';
    while (n > 0 && (out[n - 1] == '\n' || out[n - 1] == '\r' || out[n - 1] == ' '))
        out[--n] = '\0';
    return n > 0;
}

int main(int argc, char **argv) {
    if (argc < 4) {
        fprintf(stderr, "Usage: %s <cols> <rows> <container|__host__> [user]\n", argv[0]);
        return 2;
    }

    int cols = atoi(argv[1]);
    int rows = atoi(argv[2]);
    const char *target = argv[3];
    const char *user = (argc >= 5 && argv[4][0] != '\0') ? argv[4] : NULL;

    int master = -1, slave = -1;
    if (open_android_pty(&master, &slave, cols, rows) < 0) {
        perror("open_android_pty");
        return 1;
    }

    pid_t child = fork();
    if (child < 0) {
        perror("fork");
        return 1;
    }

    if (child == 0) {
        close(master);
        setsid();
        ioctl(slave, TIOCSCTTY, 0);
        dup2(slave, STDIN_FILENO);
        dup2(slave, STDOUT_FILENO);
        dup2(slave, STDERR_FILENO);
        if (slave > STDERR_FILENO) close(slave);

        setenv("TERM", "xterm-256color", 1);
        setenv("COLORTERM", "truecolor", 1);

        if (strcmp(target, "__host__") == 0) {
            const char *msg = "\033[1;36m[Googlebook OS · Android Root Shell]\033[0m\r\n";
            write_all(STDOUT_FILENO, msg, strlen(msg));
            char *sh_argv[] = { (char *)"/system/bin/sh", (char *)"-l", NULL };
            execv("/system/bin/sh", sh_argv);
            _exit(127);
        }

        if (access(DS_BIN, X_OK) != 0) {
            const char *err = "\033[1;31m[错误]\033[0m 未找到 Droidspaces 后端，请先在 Droidspaces 应用中完成初始化。\r\n";
            write_all(STDOUT_FILENO, err, strlen(err));
            _exit(1);
        }

        char name_arg[256];
        snprintf(name_arg, sizeof(name_arg), "--name=%s", target);

        if (!container_is_running(target)) {
            char msg[384];
            snprintf(msg, sizeof(msg),
                     "\033[1;36m[Droidspaces]\033[0m 容器 \033[1m%s\033[0m 当前未运行，正在启动…\r\n",
                     target);
            write_all(STDOUT_FILENO, msg, strlen(msg));
            char *start_argv[] = { (char *)DS_BIN, name_arg, (char *)"start", NULL };
            if (run_wait(start_argv) != 0) {
                const char *fail = "\r\n\033[1;31m[Droidspaces]\033[0m 启动容器失败，请检查容器配置。\r\n";
                write_all(STDOUT_FILENO, fail, strlen(fail));
                _exit(1);
            }
            const char *ok = "\033[1;32m[Droidspaces]\033[0m 容器已启动，正在接入终端…\r\n";
            write_all(STDOUT_FILENO, ok, strlen(ok));
        }

        char detected_user[128] = "";
        const char *effective_user = user;
        if (!effective_user && container_detect_default_user(target, detected_user, sizeof(detected_user))) {
            effective_user = detected_user;
        }
        if (effective_user) {
            char *enter_argv[] = { (char *)DS_BIN, name_arg, (char *)"enter", (char *)effective_user, NULL };
            execv(DS_BIN, enter_argv);
        } else {
            char *enter_argv[] = { (char *)DS_BIN, name_arg, (char *)"enter", NULL };
            execv(DS_BIN, enter_argv);
        }
        perror("exec droidspaces");
        _exit(127);
    }

    close(slave);
    signal(SIGPIPE, SIG_IGN);

    struct pollfd pfds[2];
    pfds[0].fd = master;
    pfds[0].events = POLLIN;
    pfds[1].fd = STDIN_FILENO;
    pfds[1].events = POLLIN;

    uint8_t buf[8192];
    int running = 1;
    while (running) {
        int pr = poll(pfds, 2, 200);
        if (pr < 0) {
            if (errno == EINTR) continue;
            break;
        }

        if (pfds[0].revents & (POLLIN | POLLHUP | POLLERR)) {
            ssize_t n = read(master, buf, sizeof(buf));
            if (n > 0) {
                write_all(STDOUT_FILENO, buf, (size_t)n);
            } else if (n == 0 || (errno != EAGAIN && errno != EINTR)) {
                break;
            }
        }

        if (pfds[1].revents & (POLLIN | POLLHUP | POLLERR)) {
            uint8_t tag = 0;
            int r = read_exact(STDIN_FILENO, &tag, 1);
            if (r <= 0) {
                running = 0;
                break;
            }
            if (tag == 0x00) {
                uint8_t hdr[2];
                if (read_exact(STDIN_FILENO, hdr, 2) <= 0) { running = 0; break; }
                uint16_t len = ((uint16_t)hdr[0] << 8) | hdr[1];
                while (len > 0) {
                    size_t chunk = len > sizeof(buf) ? sizeof(buf) : len;
                    if (read_exact(STDIN_FILENO, buf, chunk) <= 0) { running = 0; break; }
                    write_all(master, buf, chunk);
                    len -= (uint16_t)chunk;
                }
            } else if (tag == 0x01) {
                uint8_t sz[4];
                if (read_exact(STDIN_FILENO, sz, 4) <= 0) { running = 0; break; }
                uint16_t nc = ((uint16_t)sz[0] << 8) | sz[1];
                uint16_t nr = ((uint16_t)sz[2] << 8) | sz[3];
                if (nc >= 10 && nr >= 4) {
                    struct winsize ws;
                    memset(&ws, 0, sizeof(ws));
                    ws.ws_col = nc;
                    ws.ws_row = nr;
                    ioctl(master, TIOCSWINSZ, &ws);
                    kill(-child, SIGWINCH);
                }
            }
        }

        int st = 0;
        if (waitpid(child, &st, WNOHANG) == child) {
            /* drain remaining master output */
            fcntl(master, F_SETFL, O_NONBLOCK);
            ssize_t n;
            while ((n = read(master, buf, sizeof(buf))) > 0) {
                write_all(STDOUT_FILENO, buf, (size_t)n);
            }
            break;
        }
    }

    kill(-child, SIGHUP);
    usleep(50000);
    kill(-child, SIGTERM);
    close(master);
    int st = 0;
    waitpid(child, &st, WNOHANG);
    return 0;
}
