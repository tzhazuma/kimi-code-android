package com.azuma.kimicode;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs the bundled Kimi Code web host on the bundled Node runtime (v26).
 * Termux is only an optional command backend via the RUN_COMMAND bridge.
 */
public final class KimiRuntime {
    private static final String TAG = "KimiRuntime";
    private static final Pattern ORIGIN = Pattern.compile("\"origin\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern TOKEN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    public static final int FIRST_PORT = 58700;
    public static final int LAST_PORT = 58730;

    private static volatile int port = FIRST_PORT;

    public interface Listener {
        void onUrl(String url);
        void onExit(int rc);
    }

    public static File kimiDir(Context ctx) {
        return new File(ctx.getFilesDir(), "kimi");
    }

    public static File rtDir(Context ctx) {
        return new File(ctx.getFilesDir(), "rt");
    }

    public static int pickFreePort() {
        for (int p = FIRST_PORT; p <= LAST_PORT; p++) {
            try (java.net.ServerSocket s = new java.net.ServerSocket()) {
                s.bind(new java.net.InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), p));
                port = p;
                return p;
            } catch (Throwable ignored) { }
        }
        return FIRST_PORT;
    }

    public static void applyEnv(Map<String, String> env, Context ctx) {
        File files = ctx.getFilesDir();
        File tmp = new File(files, "tmp");
        tmp.mkdirs();
        env.put("HOME", files.getAbsolutePath());
        env.put("TMPDIR", tmp.getAbsolutePath());
        env.put("KIMI_CODE_HOME", new File(files, ".kimi-code").getAbsolutePath());
        env.put("OPENSSL_CONF", ensureOpensslConf(ctx).getAbsolutePath());
        env.put("TERMUX_PREFIX", "/data/data/com.termux/files/usr");
        env.put("TERMUX_BASH", "/data/data/com.termux/files/usr/bin/bash");

        File bundledPrefix = new File(files, "usr");
        File bundledBash = new File(bundledPrefix, "bin/bash");
        ensureShim(ctx, "bash");
        ensureShim(ctx, "sh");
        ensureToolLink(ctx, "rg", "librg.so");
        ensureTermuxCommand(ctx);

        if (bundledBash.isFile()) {
            env.put("PREFIX", bundledPrefix.getAbsolutePath());
            env.put("SHELL", bundledBash.getAbsolutePath());
            env.put("TERM", "xterm-256color");
            env.put("PATH", bundledPrefix.getAbsolutePath() + "/bin:"
                    + bundledPrefix.getAbsolutePath() + "/bin/applets:"
                    + new File(files, "bin").getAbsolutePath() + ":/system/bin");
            File caFile = new File(bundledPrefix, "etc/tls/cert.pem");
            if (caFile.isFile()) {
                env.put("CURL_CA_BUNDLE", caFile.getAbsolutePath());
                env.put("SSL_CERT_FILE", caFile.getAbsolutePath());
            }
            env.put("APT_CONFIG", new File(bundledPrefix, "etc/apt/apt.conf").getAbsolutePath());
        } else {
            env.put("SHELL", new File(new File(files, "bin"), "bash").getAbsolutePath());
            env.put("TERM", "xterm-256color");
            env.put("PATH", new File(files, "bin").getAbsolutePath() + ":/system/bin:/system/xbin");
        }
        env.put("LD_LIBRARY_PATH", rtDir(ctx).getAbsolutePath() + ":" + new File(bundledPrefix, "lib").getAbsolutePath());
    }

    public static File ensureShim(Context ctx, String name) {
        return ensureToolLink(ctx, name, "libbashsh.so");
    }

    public static File ensureToolLink(Context ctx, String name, String soName) {
        File dir = new File(ctx.getFilesDir(), "bin");
        dir.mkdirs();
        File link = new File(dir, name);
        File real = new File(ctx.getApplicationInfo().nativeLibraryDir, soName);
        try {
            Files.deleteIfExists(link.toPath());
            android.system.Os.symlink(real.getAbsolutePath(), link.getAbsolutePath());
        } catch (Throwable t) {
            LogFile.log(TAG, "symlink " + name + " failed: " + t);
        }
        return link;
    }

    private static void ensureTermuxCommand(Context ctx) {
        File script = new File(new File(ctx.getFilesDir(), "bin"), "termux");
        File parent = script.getParentFile();
        if (parent != null) parent.mkdirs();
        String body = ""
                + "#!/system/bin/sh\n"
                + "# Run a command inside Termux and print its output.\n"
                + "F=" + ctx.getFilesDir().getAbsolutePath() + "\n"
                + "RES=\"$F/termux-result\"\n"
                + "rm -f \"$RES\"\n"
                + "am broadcast -a com.azuma.kimicode.TERMUX_RUN --es cmd \"$1\" >/dev/null 2>&1\n"
                + "i=0\n"
                + "while [ ! -f \"$RES\" ] && [ $i -lt 60 ]; do sleep 0.2; i=$((i+1)); done\n"
                + "if [ ! -f \"$RES\" ]; then echo \"termux: no reply\" >&2; exit 1; fi\n"
                + "O=$(sed -n 's/.*\"out\":\"\\(.*\\)\",\"rc\".*/\\1/p' \"$RES\")\n"
                + "R=$(sed -n 's/.*\"rc\":\\([0-9-]*\\).*/\\1/p' \"$RES\")\n"
                + "printf '%b\\n' \"$O\"\n"
                + "exit ${R:-0}\n";
        try (Writer w = new OutputStreamWriter(new FileOutputStream(script), "UTF-8")) {
            w.write(body);
        } catch (Exception e) {
            LogFile.log(TAG, "write termux wrapper failed: " + e);
        }
        script.setExecutable(true, false);
    }

    public static File ensureOpensslConf(Context ctx) {
        File conf = new File(ctx.getFilesDir(), "openssl.cnf");
        if (!conf.isFile()) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(conf), "UTF-8")) {
                w.write("# kimi-code-android: intentionally empty OpenSSL config\n");
            } catch (Exception e) {
                LogFile.log(TAG, "openssl.cnf write failed: " + e);
            }
        }
        return conf;
    }

    public static Process startWeb(Context ctx, File nativeLibraryDir, Listener listener) throws Exception {
        File node = new File(nativeLibraryDir, "libnode.so");
        File script = new File(kimiDir(ctx), "dist/main.mjs");
        if (!script.isFile()) throw new IllegalStateException("kimi main.mjs missing: " + script);
        File workspace = new File(ctx.getFilesDir(), "workspace");
        workspace.mkdirs();

        List<String> cmd = Exec.cmd(node.getAbsolutePath(), script.getAbsolutePath(),
                "web", "--port", String.valueOf(pickFreePort()),
                "--host", "127.0.0.1", "--no-open", "--json");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(workspace);
        applyEnv(pb.environment(), ctx);
        LogFile.log(TAG, "exec: " + String.join(" ", cmd));

        final Process p = pb.start();
        final Writer out = new OutputStreamWriter(new FileOutputStream(new File(ctx.getFilesDir(), "kimi-web.stdout.log")));
        final boolean[] reported = {false};

        Thread tOut = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    out.write(line + "\n"); out.flush();
                    String trimmed = line.trim();
                    if (trimmed.startsWith("{")) {
                        Matcher mo = ORIGIN.matcher(trimmed);
                        Matcher mt = TOKEN.matcher(trimmed);
                        if (mo.find() && mt.find() && !reported[0]) {
                            reported[0] = true;
                            String url = mo.group(1) + "/#token=" + mt.group(1);
                            LogFile.log(TAG, "kimi ready url host=" + mo.group(1));
                            if (listener != null) listener.onUrl(url);
                        }
                    }
                }
            } catch (Exception ignored) { }
        }, "kimi-stdout");

        Thread tErr = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) LogFile.log(TAG, "kimi! " + line);
            } catch (Exception ignored) { }
        }, "kimi-stderr");

        tOut.setDaemon(true); tErr.setDaemon(true);
        tOut.start(); tErr.start();

        Thread waiter = new Thread(() -> {
            try {
                int rc = p.waitFor();
                out.close();
                LogFile.log(TAG, "kimi web exited rc=" + rc);
                if (listener != null) listener.onExit(rc);
            } catch (Exception ignored) { }
        }, "kimi-wait");
        waiter.setDaemon(true);
        waiter.start();
        return p;
    }

    private KimiRuntime() {}
}
