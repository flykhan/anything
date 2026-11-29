#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

/* Private debug relay. No command arguments, input files, network or privileged launcher. */
#if defined(__ANDROID__)
#define LOCAL_SHELL "/system/bin/sh"
#elif defined(PTY_HOST_TEST)
#define LOCAL_SHELL "/bin/sh"
#else
#error "Only Android or explicit POSIX host tests are supported"
#endif

enum { LINE = 1, SIZE = 2, BREAK = 3, MAX_LINE = 4095, COLS_MAX = 240, ROWS_MAX = 120 };
static volatile sig_atomic_t stopping;

static void stop(int signum) { (void)signum; stopping = 1; }

static int nonblock(int fd) {
    int flags = fcntl(fd, F_GETFL);
    return flags < 0 ? -1 : fcntl(fd, F_SETFL, flags | O_NONBLOCK);
}

static int set_size(int fd, unsigned rows, unsigned cols) {
    if (rows < 4 || rows > ROWS_MAX || cols < 16 || cols > COLS_MAX) return -1;
    struct winsize size = {.ws_row = (unsigned short)rows, .ws_col = (unsigned short)cols};
    return ioctl(fd, TIOCSWINSZ, &size);
}

static void terminate(pid_t child, int master) {
    /* Hang up only the current foreground terminal job, if it belongs to this session. */
    pid_t foreground = tcgetpgrp(master);
    if (foreground > 0 && getsid(foreground) == child) (void)kill(-foreground, SIGHUP);
    close(master);
    (void)kill(child, SIGHUP);
    int status;
    for (int tick = 0; tick < 20; ++tick) {
        pid_t found = waitpid(child, &status, WNOHANG);
        if (found == child || (found < 0 && errno != EINTR)) return;
        struct timespec delay = {0, 10000000};
        (void)nanosleep(&delay, NULL);
    }
    (void)kill(child, SIGKILL);
    while (waitpid(child, &status, 0) < 0 && errno == EINTR) {}
}

static int should_retry(void) {return errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR;}

static int relay(int master) {
    unsigned char head[3], payload[MAX_LINE], output[8192];
    size_t header = 0, size = 0, received = 0, sent = 0, out_size = 0, out_sent = 0;
    int ended = 0;
    while (!stopping) {
        if (ended && out_sent == out_size) return 0;
        struct pollfd fds[3] = {
            {STDIN_FILENO, ended || (header == sizeof(head) && size == received) ? 0 : POLLIN, 0},
            {ended || out_sent < out_size ? -1 : master,
                (short)(POLLIN | (header == sizeof(head) && size == received ? POLLOUT : 0)), 0},
            {STDOUT_FILENO, out_sent < out_size ? POLLOUT : 0, 0},
        };
        if (poll(fds, 3, 200) < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (stopping) break;
        if (fds[0].revents & (POLLHUP | POLLERR | POLLNVAL)) return 0;
        if (fds[2].revents & (POLLHUP | POLLERR | POLLNVAL)) return 0;
        if (!ended && (fds[0].revents & POLLIN)) {
            if (header < sizeof(head)) {
                ssize_t n = read(STDIN_FILENO, head + header, sizeof(head) - header);
                if (n == 0 || (n < 0 && !should_retry())) return 0;
                if (n > 0) header += (size_t)n;
                if (header == sizeof(head)) {
                    size = ((size_t)head[1] << 8) | head[2];
                    if (!((head[0] == LINE && size >= 2 && size <= MAX_LINE)
                        || (head[0] == SIZE && size == 4) || (head[0] == BREAK && size == 0))) return -1;
                    if (head[0] == BREAK) {payload[0] = 3; size = received = 1;}
                }
            } else {
                ssize_t n = read(STDIN_FILENO, payload + received, size - received);
                if (n == 0 || (n < 0 && !should_retry())) return 0;
                if (n > 0) received += (size_t)n;
                if (received == size) {
                    if (head[0] == SIZE) {
                        if (set_size(master, ((unsigned)payload[0] << 8) | payload[1],
                            ((unsigned)payload[2] << 8) | payload[3]) < 0) return -1;
                        header = size = received = sent = 0;
                    } else {
                        /* Last byte submits; forbid raw terminal control input on the line path. */
                        if (payload[size - 1] != '\n') return -1;
                        for (size_t i = 0; i + 1 < size; ++i)
                            if ((payload[i] < 32 && payload[i] != '\t') || payload[i] == 127) return -1;
                    }
                }
            }
        }
        if (fds[2].revents & POLLOUT) {
            ssize_t n = write(STDOUT_FILENO, output + out_sent, out_size - out_sent);
            if (n < 0 && !should_retry()) return 0;
            if (n > 0) out_sent += (size_t)n;
        }
        if (!ended && out_sent == out_size && (fds[1].revents & (POLLIN | POLLHUP | POLLERR))) {
            ssize_t n = read(master, output, sizeof(output));
            if (n > 0) {out_size = (size_t)n; out_sent = 0;}
            else if (n == 0 || !should_retry()) ended = 1;
        }
        if (!ended && (fds[1].revents & POLLOUT) && header == sizeof(head) && size == received) {
            ssize_t n = write(master, payload + sent, size - sent);
            if (n < 0 && !should_retry()) return 0;
            if (n > 0) sent += (size_t)n;
            if (sent == size) header = size = received = sent = 0;
        }
        if (fds[1].revents & POLLNVAL) return -1;
    }
    return 0;
}

int main(int argc, char **argv) {
    (void)argv;
    if (argc != 1 || getuid() != geteuid()
#if defined(__ANDROID__)
            || getuid() == 0
#endif
    ) return 1;
    umask(0077);
    struct sigaction action;
    memset(&action, 0, sizeof(action));
    sigemptyset(&action.sa_mask);
    action.sa_handler = stop;
    if (sigaction(SIGTERM, &action, NULL) || sigaction(SIGINT, &action, NULL)
            || sigaction(SIGHUP, &action, NULL)) return 1;
    action.sa_handler = SIG_IGN;
    if (sigaction(SIGPIPE, &action, NULL)) return 1;

    int master = posix_openpt(O_RDWR | O_NOCTTY | O_CLOEXEC);
    char path[128];
    if (master < 0 || grantpt(master) || unlockpt(master) || ptsname_r(master, path, sizeof(path))) return 1;
    int slave = open(path, O_RDWR | O_NOCTTY | O_CLOEXEC);
    if (slave < 0) return 1;
    struct termios config;
    if (tcgetattr(slave, &config) || set_size(slave, 24, 80)) return 1;
    config.c_lflag |= ISIG | ICANON;
    config.c_lflag &= ~(ECHO | ECHONL);
    config.c_cc[VINTR] = 3;
    if (tcsetattr(slave, TCSANOW, &config) || nonblock(master) || nonblock(STDIN_FILENO)
            || nonblock(STDOUT_FILENO)) return 1;

    pid_t relay_pid = getpid(), child = fork();
    if (child < 0) return 1;
    if (child == 0) {
        if (prctl(PR_SET_PDEATHSIG, SIGKILL) || getppid() != relay_pid || setsid() < 0
                || ioctl(slave, TIOCSCTTY, 0) || dup2(slave, STDIN_FILENO) < 0
                || dup2(slave, STDOUT_FILENO) < 0 || dup2(slave, STDERR_FILENO) < 0) _exit(126);
        close(master); close(slave);
        action.sa_handler = SIG_DFL;
        if (sigaction(SIGPIPE, &action, NULL) || sigaction(SIGTERM, &action, NULL)
                || sigaction(SIGINT, &action, NULL) || sigaction(SIGHUP, &action, NULL)) _exit(126);
        if (setenv("PS1", "", 1) || setenv("PS2", "", 1) || setenv("ENV", "", 1)
                || setenv("TERM", "dumb", 1)) _exit(126);
        execl(LOCAL_SHELL, "sh", "-i", (char *)0);
        _exit(126);
    }
    close(slave);
    int result = relay(master);
    terminate(child, master);
    return result ? 1 : 0;
}
