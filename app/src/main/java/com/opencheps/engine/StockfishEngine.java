package com.opencheps.engine;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, serialized UCI client for the bundled Stockfish process. */
public class StockfishEngine {
    public static class Pv {
        public final String uci;
        public final int cp;
        public final boolean mate;
        public final int depth;
        public final String line;

        public Pv(String uci, int cp, boolean mate) {
            this(uci, cp, mate, 0, uci);
        }

        public Pv(String uci, int cp, boolean mate, int depth, String line) {
            this.uci = uci;
            this.cp = cp;
            this.mate = mate;
            this.depth = depth;
            this.line = line == null ? uci : line;
        }
    }

    private static final String TAG = "OC/Engine";
    private static final long START_TIMEOUT_MS = 7000L;
    private static final long SEARCH_GRACE_MS = 4500L;

    private final Object writeLock = new Object();
    private final AtomicBoolean searching = new AtomicBoolean(false);
    private volatile Process proc;
    private volatile BufferedWriter in;
    private volatile BufferedReader out;
    private volatile boolean ready;
    private volatile boolean closing;
    private volatile int currentMultiPv = 0;

    public synchronized void start(Context ctx) throws Exception {
        if (ready && proc != null && proc.isAlive()) return;
        closing = false;
        ApplicationInfo ai = ctx.getApplicationInfo();
        File bin = new File(ai.nativeLibraryDir, "libstockfish.so");
        if (!bin.isFile()) {
            throw new IllegalStateException("Stockfish native library is missing.");
        }

        ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath());
        pb.redirectErrorStream(true);
        pb.directory(ctx.getFilesDir());
        proc = pb.start();
        in = new BufferedWriter(new OutputStreamWriter(
                proc.getOutputStream(), StandardCharsets.US_ASCII));
        out = new BufferedReader(new InputStreamReader(
                proc.getInputStream(), StandardCharsets.US_ASCII));

        try {
            send("uci");
            waitFor("uciok", START_TIMEOUT_MS);
            int threads = Math.max(1, Math.min(2, Runtime.getRuntime().availableProcessors()));
            send("setoption name Threads value " + threads);
            send("setoption name Hash value 32");
            send("setoption name Move Overhead value 80");
            send("setoption name UCI_LimitStrength value false");
            send("setoption name Ponder value false");
            setMultiPv(1);
            send("isready");
            waitFor("readyok", START_TIMEOUT_MS);
            ready = true;
            Log.i(TAG, "Stockfish ready: " + bin.getAbsolutePath()
                    + " · threads=" + threads);
        } catch (Exception e) {
            stop();
            throw e;
        }
    }

    private void setMultiPv(int value) throws Exception {
        int safe = Math.max(1, Math.min(3, value));
        if (safe != currentMultiPv) {
            send("setoption name MultiPV value " + safe);
            currentMultiPv = safe;
        }
    }

    public List<Pv> topMoves(String fen, int movetimeMs, int multiPv) throws Exception {
        if (!ready || closing || proc == null || !proc.isAlive()) {
            throw new IllegalStateException("Stockfish is not ready.");
        }
        if (!searching.compareAndSet(false, true)) {
            throw new IllegalStateException("Stockfish is already analysing a position.");
        }

        try {
            int count = Math.max(1, Math.min(3, multiPv));
            int time = Math.max(150, Math.min(15000, movetimeMs));
            setMultiPv(count);
            send("ucinewgame");
            send("position fen " + fen);
            send("go movetime " + time);

            String[] bestByIdx = new String[count + 1];
            String[] lineByIdx = new String[count + 1];
            int[] cpByIdx = new int[count + 1];
            int[] depthByIdx = new int[count + 1];
            boolean[] mateByIdx = new boolean[count + 1];

            long deadline = SystemClock.elapsedRealtime() + time + SEARCH_GRACE_MS;
            String bestMove = null;
            while (!closing && SystemClock.elapsedRealtime() < deadline) {
                if (out != null && out.ready()) {
                    String raw = out.readLine();
                    if (raw == null) throw new IllegalStateException("Stockfish output closed.");
                    String line = raw.trim();
                    if (line.startsWith("bestmove")) {
                        String[] parts = line.split("\\s+");
                        if (parts.length > 1) bestMove = parts[1];
                        break;
                    }
                    if (!line.startsWith("info ") || !line.contains(" pv ")) continue;

                    String[] tok = line.split("\\s+");
                    int idx = 1;
                    int depth = 0;
                    int cp = 0;
                    boolean mate = false;
                    boolean hasScore = false;
                    boolean bound = false;
                    StringBuilder pvLine = new StringBuilder();
                    for (int i = 1; i < tok.length; i++) {
                        String token = tok[i];
                        if ("multipv".equals(token) && i + 1 < tok.length) {
                            idx = parseSafe(tok[++i], 1);
                        } else if ("depth".equals(token) && i + 1 < tok.length) {
                            depth = parseSafe(tok[++i], 0);
                        } else if ("score".equals(token) && i + 2 < tok.length) {
                            String kind = tok[++i];
                            int value = parseSafe(tok[++i], 0);
                            if ("cp".equals(kind)) {
                                cp = value;
                                hasScore = true;
                            } else if ("mate".equals(kind)) {
                                mate = true;
                                cp = value > 0 ? 100000 - value : -100000 - value;
                                hasScore = true;
                            }
                        } else if ("lowerbound".equals(token) || "upperbound".equals(token)) {
                            bound = true;
                        } else if ("pv".equals(token)) {
                            for (int j = i + 1; j < tok.length; j++) {
                                if (pvLine.length() > 0) pvLine.append(' ');
                                pvLine.append(tok[j]);
                            }
                            break;
                        }
                    }

                    if (!bound && hasScore && pvLine.length() >= 4
                            && idx >= 1 && idx <= count
                            && depth >= depthByIdx[idx]) {
                        String pv = pvLine.toString();
                        String firstMove = pv.split(" ")[0];
                        if (isUciMove(firstMove)) {
                            bestByIdx[idx] = firstMove;
                            lineByIdx[idx] = pv;
                            cpByIdx[idx] = cp;
                            mateByIdx[idx] = mate;
                            depthByIdx[idx] = depth;
                        }
                    }
                } else {
                    if (proc == null || !proc.isAlive()) {
                        throw new IllegalStateException("Stockfish stopped during analysis.");
                    }
                    SystemClock.sleep(5L);
                }
            }

            if (bestMove == null && !closing) {
                try { send("stop"); } catch (Exception ignored) {}
                throw new IllegalStateException("Stockfish analysis timed out.");
            }

            List<Pv> result = new ArrayList<>();
            for (int i = 1; i <= count; i++) {
                if (bestByIdx[i] != null) {
                    result.add(new Pv(bestByIdx[i], cpByIdx[i], mateByIdx[i],
                            depthByIdx[i], lineByIdx[i]));
                }
            }
            if (result.isEmpty() && isUciMove(bestMove)) {
                result.add(new Pv(bestMove, 0, false, 0, bestMove));
            }
            return result;
        } finally {
            searching.set(false);
        }
    }

    private boolean isUciMove(String value) {
        if (value == null) return false;
        return value.matches("[a-h][1-8][a-h][1-8][qrbnQRBN]?");
    }

    private int parseSafe(String value, int fallback) {
        try { return Integer.parseInt(value); }
        catch (Exception ignored) { return fallback; }
    }

    private void send(String command) throws Exception {
        synchronized (writeLock) {
            BufferedWriter writer = in;
            if (writer == null) throw new IllegalStateException("Stockfish input is closed.");
            writer.write(command);
            writer.newLine();
            writer.flush();
        }
    }

    private void waitFor(String token, long timeoutMs) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (!closing && SystemClock.elapsedRealtime() < deadline) {
            BufferedReader reader = out;
            if (reader != null && reader.ready()) {
                String line = reader.readLine();
                if (line == null) throw new IllegalStateException("Stockfish output closed.");
                if (line.contains(token)) return;
            } else {
                Process process = proc;
                if (process == null || !process.isAlive()) {
                    throw new IllegalStateException("Stockfish exited before " + token + ".");
                }
                SystemClock.sleep(5L);
            }
        }
        throw new IllegalStateException("Timed out waiting for Stockfish " + token + ".");
    }

    public void stop() {
        closing = true;
        ready = false;
        try { send("stop"); } catch (Exception ignored) {}
        try { send("quit"); } catch (Exception ignored) {}
        Process process = proc;
        proc = null;
        if (process != null) {
            try { process.destroy(); } catch (Exception ignored) {}
        }
        synchronized (writeLock) {
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            in = null;
            out = null;
        }
        currentMultiPv = 0;
    }
}
