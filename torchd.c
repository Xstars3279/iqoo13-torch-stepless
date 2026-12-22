#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <pthread.h>
#include <sched.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#define UDP_PORT 47321
#define CFG_PATH "/data/local/tmp/torch_cfg"

typedef struct {
    int on;
    int low[4];
    int high[4];
    double duty;   // 0..100
    double freq;   // Hz
    int quit;
    uint64_t seq;
} State;

static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_cv = PTHREAD_COND_INITIALIZER;
static State g_st = {0, {0,0,0,0}, {0,0,0,0}, 0.0, 100.0, 0, 0};

typedef struct {
    int on;
    double percent;
    int moon;
    int unlockLow;
    int unlockBoost;
    int useGamma;
    int usePwm;
    int pwmFreq;
    int powerBtnOff;
    double savedPct;
    int takeoverEnabled;
    int moonLedMode; // 0..3 fixed LED, 4 = auto rotate
    int moonLedIdx;  // 0..3 current LED index
} CfgState;

static CfgState g_cfg = {0, 35.0, 0, 0, 0, 1, 1, 150, 1, 35.0, 1, 4, 0};

static void save_cfg_locked(void) {
    FILE *f = fopen(CFG_PATH, "w");
    if (!f) return;
    fprintf(f, "%d %d %d %d %.2f %d %d %d %d %.2f %d %d %d\n",
            g_cfg.pwmFreq, g_cfg.useGamma, g_cfg.unlockBoost,
            g_cfg.on, g_cfg.percent, g_cfg.moon,
            g_cfg.unlockLow, g_cfg.usePwm, g_cfg.powerBtnOff, g_cfg.savedPct,
            g_cfg.takeoverEnabled, g_cfg.moonLedMode, g_cfg.moonLedIdx);
    fclose(f);
    chmod(CFG_PATH, 0666);
}

static void load_cfg(void) {
    FILE *f = fopen(CFG_PATH, "r");
    if (!f) {
        pthread_mutex_lock(&g_mu);
        save_cfg_locked();
        pthread_mutex_unlock(&g_mu);
        return;
    }
    char buf[256];
    if (fgets(buf, sizeof(buf), f)) {
        int freq = 150, gamma = 1, boost = 0, on = 0, moon = 0, low = 0, pwm = 1, pwr = 1;
        int takeover = 1, mMode = 4, mIdx = 0;
        double pct = 35.0, saved = 35.0;
        int n = sscanf(buf, "%d %d %d %d %lf %d %d %d %d %lf %d %d %d",
                       &freq, &gamma, &boost, &on, &pct, &moon, &low, &pwm, &pwr, &saved,
                       &takeover, &mMode, &mIdx);
        pthread_mutex_lock(&g_mu);
        if (n >= 1 && (freq == 100 || freq == 150 || freq == 200)) g_cfg.pwmFreq = freq;
        if (n >= 2) g_cfg.useGamma = gamma ? 1 : 0;
        if (n >= 3) g_cfg.unlockBoost = boost ? 1 : 0;
        if (n >= 5 && pct >= 0.0 && pct <= 147.0) g_cfg.percent = pct;
        if (n >= 7) g_cfg.unlockLow = low ? 1 : 0;
        if (n >= 8) g_cfg.usePwm = pwm ? 1 : 0;
        if (n >= 9) g_cfg.powerBtnOff = pwr ? 1 : 0;
        if (n >= 10 && saved >= 1.0 && saved <= 147.0) g_cfg.savedPct = saved;
        if (n >= 11) g_cfg.takeoverEnabled = takeover ? 1 : 0;
        if (n >= 12 && mMode >= 0 && mMode <= 4) g_cfg.moonLedMode = mMode;
        if (n >= 13 && mIdx >= 0 && mIdx <= 3) g_cfg.moonLedIdx = mIdx;
        g_cfg.on = 0;
        g_cfg.moon = 0;
        save_cfg_locked();
        pthread_mutex_unlock(&g_mu);
    }
    fclose(f);
}

static int g_fd_sw = -1;
static int g_fd_t[4] = {-1, -1, -1, -1};
static int g_udp_sock = -1;
static int g_sw_on = -1;
static int g_cur_t[4] = {-1, -1, -1, -1};
static int g_cur_mask = 0;

static int vec_mask(const int v[4]) {
    int m = 0;
    for (int i = 0; i < 4; i++) if (v[i] > 0) m |= (1 << i);
    return m;
}

static void on_sig(int sig) {
    (void)sig;
    pthread_mutex_lock(&g_mu);
    g_st.quit = 1;
    g_st.seq++;
    pthread_cond_broadcast(&g_cv);
    pthread_mutex_unlock(&g_mu);
}

static uint64_t now_ns(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (uint64_t)ts.tv_sec * 1000000000ULL + (uint64_t)ts.tv_nsec;
}

static void write_fd(int fd, int val) {
    if (fd < 0) return;
    char buf[16];
    int len = snprintf(buf, sizeof(buf), "%d\n", val);
    ssize_t r = pwrite(fd, buf, (size_t)len, 0);
    (void)r;
}

static void apply_sw(int on) {
    if (g_sw_on != on) {
        write_fd(g_fd_sw, on);
        g_sw_on = on;
    }
}

static void apply_vec_latched(const int v[4]) {
    int new_mask = vec_mask(v);
    // PM8550 switch_2 requires off->write->on relatch when active channel mask changes
    // (e.g. switching from 4-LED [7,7,7,7] to single-LED moonlight [15,0,0,0]).
    if (g_sw_on == 1 && new_mask != g_cur_mask) {
        write_fd(g_fd_sw, 0);
        g_sw_on = 0;
    }
    for (int i = 0; i < 4; i++) {
        if (g_cur_t[i] != v[i] || new_mask != g_cur_mask) {
            write_fd(g_fd_t[i], v[i]);
            g_cur_t[i] = v[i];
        }
    }
    g_cur_mask = new_mask;
    apply_sw(new_mask != 0 ? 1 : 0);
}

static void restore_triggers(void) {
    static const char *paths[5] = {
        "/sys/class/leds/led:switch_2/trigger",
        "/sys/class/leds/led:torch_0/trigger",
        "/sys/class/leds/led:torch_1/trigger",
        "/sys/class/leds/led:torch_2/trigger",
        "/sys/class/leds/led:torch_3/trigger"
    };
    static const char *names[5] = {
        "switch2_trigger\n",
        "torch0_trigger\n",
        "torch1_trigger\n",
        "torch2_trigger\n",
        "torch3_trigger\n"
    };
    for (int i = 0; i < 5; i++) {
        int fd = open(paths[i], O_WRONLY);
        if (fd >= 0) {
            ssize_t r = write(fd, names[i], strlen(names[i]));
            (void)r;
            close(fd);
        }
    }
}

static void force_off(void) {
    write_fd(g_fd_sw, 0);
    g_sw_on = 0;
    for (int i = 0; i < 4; i++) {
        write_fd(g_fd_t[i], 0);
        g_cur_t[i] = 0;
    }
    g_cur_mask = 0;
    restore_triggers();
}

static int clamp_int(int v, int lo, int hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

static int same_vec(const int a[4], const int b[4]) {
    return a[0] == b[0] && a[1] == b[1] && a[2] == b[2] && a[3] == b[3];
}

static int all_zero(const int a[4]) {
    return a[0] <= 0 && a[1] <= 0 && a[2] <= 0 && a[3] <= 0;
}

static void boost_realtime(void) {
    struct sched_param sp;
    memset(&sp, 0, sizeof(sp));
    sp.sched_priority = 50;
    if (pthread_setschedparam(pthread_self(), SCHED_FIFO, &sp) != 0) {
        setpriority(PRIO_PROCESS, 0, -19);
    }
}

static void sleep_abs(uint64_t target_ns) {
    struct timespec ts;
    ts.tv_sec = (time_t)(target_ns / 1000000000ULL);
    ts.tv_nsec = (long)(target_ns % 1000000000ULL);
    clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL);
}

static void *worker_thread(void *arg) {
    (void)arg;
    boost_realtime();

    uint64_t seen_seq = 0;

    while (1) {
        State st;
        pthread_mutex_lock(&g_mu);
        while (!g_st.quit && g_st.seq == seen_seq) {
            pthread_cond_wait(&g_cv, &g_mu);
        }
        st = g_st;
        seen_seq = g_st.seq;
        pthread_mutex_unlock(&g_mu);

        if (st.quit) break;

        if (!st.on || (all_zero(st.low) && all_zero(st.high))) {
            force_off();
            continue;
        }

        // Pure static DC mode (0% CPU while idle)
        if (same_vec(st.low, st.high) || st.duty <= 0.0 || st.duty >= 100.0 || st.freq <= 0.0) {
            const int *v = (st.duty >= 100.0) ? st.high : st.low;
            if (all_zero(v)) {
                force_off();
            } else {
                apply_vec_latched(v);
            }
            continue;
        }

        // Hybrid shallow PWM mode (only writes channels that actually differ!)
        uint64_t period_ns = (uint64_t)(1e9 / st.freq);
        if (period_ns < 3333333ULL) period_ns = 3333333ULL; // cap <= 300 Hz
        uint64_t on_ns = (uint64_t)(period_ns * (st.duty / 100.0));
        // Keep pulses long enough that SPMI write latency doesn't distort duty cycle
        const uint64_t min_pulse_ns = 600000ULL;
        if (on_ns < min_pulse_ns) on_ns = min_pulse_ns;
        if (on_ns > period_ns - min_pulse_ns) on_ns = period_ns - min_pulse_ns;

        apply_vec_latched(st.low);

        int diff_idx[4];
        int ndiff = 0;
        for (int i = 0; i < 4; i++) {
            if (st.low[i] != st.high[i]) diff_idx[ndiff++] = i;
        }

        uint64_t next = now_ns();
        while (1) {
            pthread_mutex_lock(&g_mu);
            int changed = (g_st.quit || g_st.seq != seen_seq);
            pthread_mutex_unlock(&g_mu);
            if (changed) break;

            // High phase: only touch differing channels
            for (int k = 0; k < ndiff; k++) {
                int i = diff_idx[k];
                write_fd(g_fd_t[i], st.high[i]);
                g_cur_t[i] = st.high[i];
            }
            sleep_abs(next + on_ns);

            pthread_mutex_lock(&g_mu);
            changed = (g_st.quit || g_st.seq != seen_seq);
            pthread_mutex_unlock(&g_mu);
            if (changed) break;

            // Low phase: only touch differing channels
            for (int k = 0; k < ndiff; k++) {
                int i = diff_idx[k];
                write_fd(g_fd_t[i], st.low[i]);
                g_cur_t[i] = st.low[i];
            }

            next += period_ns;
            uint64_t now = now_ns();
            // Do not burst-catch up after a stall (prevents irregular flicker bursts)
            if (next < now) next = now + 200000ULL;
            sleep_abs(next);
        }
    }

    force_off();
    return NULL;
}

static int process_line(const char *line, char *reply, size_t rlen) {
    int on = 0, l0 = 0, l1 = 0, l2 = 0, l3 = 0, h0 = 0, h1 = 0, h2 = 0, h3 = 0;
    int low = 0, high = 0;
    double duty = 0.0, freq = 100.0;

    if (strncmp(line, "QUIT", 4) == 0) {
        if (reply) snprintf(reply, rlen, "OK QUIT\n");
        return 1; // quit
    } else if (strncmp(line, "PING", 4) == 0) {
        if (reply) snprintf(reply, rlen, "OK PONG\n");
    } else if (strncmp(line, "GET", 3) == 0) {
        pthread_mutex_lock(&g_mu);
        if (reply) {
            snprintf(reply, rlen, "STATE %d %.2f %d %d %d %d %d %d %d %.2f %d %d %d\n",
                     g_cfg.on, g_cfg.percent, g_cfg.moon,
                     g_cfg.unlockLow, g_cfg.unlockBoost, g_cfg.useGamma,
                     g_cfg.usePwm, g_cfg.pwmFreq, g_cfg.powerBtnOff, g_cfg.savedPct,
                     g_cfg.takeoverEnabled, g_cfg.moonLedMode, g_cfg.moonLedIdx);
        }
        pthread_mutex_unlock(&g_mu);
    } else if (strncmp(line, "SYNC", 4) == 0) {
        int c_on = 0, c_moon = 0, c_low = 0, c_boost = 0, c_gamma = 1, c_pwm = 1, c_freq = 150, c_pwr = 1;
        int c_take = 1, c_mMode = 4, c_mIdx = 0;
        double c_pct = 35.0, c_saved = 35.0;
        int sn = sscanf(line, "SYNC %d %lf %d %d %d %d %d %d %d %lf %d %d %d",
                        &c_on, &c_pct, &c_moon, &c_low, &c_boost, &c_gamma, &c_pwm, &c_freq, &c_pwr, &c_saved,
                        &c_take, &c_mMode, &c_mIdx);
        if (sn >= 9) {
            pthread_mutex_lock(&g_mu);
            g_cfg.on = c_on ? 1 : 0;
            if (c_pct >= 0.0 && c_pct <= 147.0) g_cfg.percent = c_pct;
            g_cfg.moon = c_moon ? 1 : 0;
            g_cfg.unlockLow = c_low ? 1 : 0;
            g_cfg.unlockBoost = c_boost ? 1 : 0;
            g_cfg.useGamma = c_gamma ? 1 : 0;
            g_cfg.usePwm = c_pwm ? 1 : 0;
            if (c_freq == 100 || c_freq == 150 || c_freq == 200) g_cfg.pwmFreq = c_freq;
            g_cfg.powerBtnOff = c_pwr ? 1 : 0;
            if (sn >= 10 && c_saved >= 1.0 && c_saved <= 147.0) g_cfg.savedPct = c_saved;
            if (sn >= 11) g_cfg.takeoverEnabled = c_take ? 1 : 0;
            if (sn >= 12 && c_mMode >= 0 && c_mMode <= 4) g_cfg.moonLedMode = c_mMode;
            if (sn >= 13 && c_mIdx >= 0 && c_mIdx <= 3) g_cfg.moonLedIdx = c_mIdx;
            save_cfg_locked();
            pthread_mutex_unlock(&g_mu);
        }
        if (reply) snprintf(reply, rlen, "OK SYNC\n");
    } else if (strncmp(line, "OFF", 3) == 0) {
        pthread_mutex_lock(&g_mu);
        if (g_st.on != 0) {
            g_st.on = 0;
            g_st.seq++;
            pthread_cond_broadcast(&g_cv);
        }
        g_cfg.on = 0;
        g_cfg.moon = 0;
        save_cfg_locked();
        pthread_mutex_unlock(&g_mu);
        if (reply) snprintf(reply, rlen, "OK OFF\n");
    } else if (sscanf(line, "SET4 %d %d %d %d %d %d %d %d %d %lf %lf",
                      &on, &l0, &l1, &l2, &l3, &h0, &h1, &h2, &h3, &duty, &freq) >= 10) {
        int nl[4] = {clamp_int(l0,0,120), clamp_int(l1,0,120), clamp_int(l2,0,120), clamp_int(l3,0,120)};
        int nh[4] = {clamp_int(h0,0,120), clamp_int(h1,0,120), clamp_int(h2,0,120), clamp_int(h3,0,120)};
        int non = on ? 1 : 0;
        double nduty = duty < 0 ? 0 : (duty > 100 ? 100 : duty);
        double nfreq = freq < 20 ? 20 : (freq > 300 ? 300 : freq);
        pthread_mutex_lock(&g_mu);
        if (g_st.on != non || !same_vec(g_st.low, nl) || !same_vec(g_st.high, nh)
                || g_st.duty != nduty || g_st.freq != nfreq) {
            g_st.on = non;
            for (int i = 0; i < 4; i++) { g_st.low[i] = nl[i]; g_st.high[i] = nh[i]; }
            g_st.duty = nduty;
            g_st.freq = nfreq;
            g_st.seq++;
            pthread_cond_broadcast(&g_cv);
        }
        if (!non) {
            g_cfg.on = 0;
            g_cfg.moon = 0;
            save_cfg_locked();
        }
        pthread_mutex_unlock(&g_mu);
        if (reply) snprintf(reply, rlen, "OK SET4\n");
    } else if (sscanf(line, "SET %d %d %d %lf %lf", &on, &low, &high, &duty, &freq) >= 4) {
        low = clamp_int(low, 0, 120);
        high = clamp_int(high, 0, 120);
        pthread_mutex_lock(&g_mu);
        g_st.on = on ? 1 : 0;
        for (int i = 0; i < 4; i++) {
            g_st.low[i] = low;
            g_st.high[i] = high;
        }
        g_st.duty = duty < 0 ? 0 : (duty > 100 ? 100 : duty);
        g_st.freq = freq < 20 ? 20 : (freq > 300 ? 300 : freq);
        g_st.seq++;
        pthread_cond_broadcast(&g_cv);
        pthread_mutex_unlock(&g_mu);
        if (reply) snprintf(reply, rlen, "OK SET\n");
    }
    return 0;
}

static void *udp_thread(void *arg) {
    (void)arg;
    int s = socket(AF_INET, SOCK_DGRAM, 0);
    if (s < 0) return NULL;
    g_udp_sock = s;
    int reuse = 1;
    setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &reuse, sizeof(reuse));
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(UDP_PORT);
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (bind(s, (struct sockaddr *)&addr, sizeof(addr)) != 0) {
        close(s);
        g_udp_sock = -1;
        return NULL;
    }
    char buf[256];
    char reply[160];
    struct sockaddr_in cli;
    while (1) {
        socklen_t clen = sizeof(cli);
        ssize_t n = recvfrom(s, buf, sizeof(buf) - 1, 0, (struct sockaddr *)&cli, &clen);
        if (n <= 0) continue;
        buf[n] = '\0';
        snprintf(reply, sizeof(reply), "OK\n");
        int q = process_line(buf, reply, sizeof(reply));
        sendto(s, reply, strlen(reply), 0, (struct sockaddr *)&cli, clen);
        if (q == 1) {
            pthread_mutex_lock(&g_mu);
            g_st.quit = 1;
            g_st.seq++;
            pthread_cond_broadcast(&g_cv);
            pthread_mutex_unlock(&g_mu);
            break;
        }
    }
    close(s);
    return NULL;
}

int main(int argc, char **argv) {
    int daemon_mode = (argc > 1 && strcmp(argv[1], "--daemon") == 0);
    signal(SIGINT, on_sig);
    signal(SIGTERM, on_sig);
    signal(SIGPIPE, SIG_IGN);

    g_fd_sw = open("/sys/class/leds/led:switch_2/brightness", O_WRONLY);
    char path[128];
    for (int i = 0; i < 4; i++) {
        snprintf(path, sizeof(path), "/sys/class/leds/led:torch_%d/brightness", i);
        g_fd_t[i] = open(path, O_WRONLY);
    }
    if (g_fd_sw < 0 || g_fd_t[0] < 0 || g_fd_t[1] < 0 || g_fd_t[2] < 0 || g_fd_t[3] < 0) {
        fprintf(stderr, "ERR open leds: %s\n", strerror(errno));
        return 1;
    }

    force_off();
    load_cfg();

    pthread_t th, uth;
    if (pthread_create(&th, NULL, worker_thread, NULL) != 0) {
        fprintf(stderr, "ERR pthread_create\n");
        return 1;
    }
    if (pthread_create(&uth, NULL, udp_thread, NULL) != 0) {
        fprintf(stderr, "ERR pthread_create udp\n");
        return 1;
    }

    printf("READY\n");
    fflush(stdout);

    if (daemon_mode) {
        pthread_detach(uth);
        pthread_join(th, NULL);
    } else {
        pthread_detach(uth);
        char line[256], reply[160];
        while (fgets(line, sizeof(line), stdin) != NULL) {
            reply[0] = '\0';
            if (process_line(line, reply, sizeof(reply)) == 1) break;
            if (reply[0]) {
                fputs(reply, stdout);
                fflush(stdout);
            }
        }
        pthread_mutex_lock(&g_mu);
        g_st.quit = 1;
        g_st.seq++;
        pthread_cond_broadcast(&g_cv);
        pthread_mutex_unlock(&g_mu);
        pthread_join(th, NULL);
    }

    if (g_udp_sock >= 0) close(g_udp_sock);
    close(g_fd_sw);
    for (int i = 0; i < 4; i++) close(g_fd_t[i]);
    return 0;
}
