package com.kotobacraft.speech;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Best-effort auto start of the Python speech sidecar ({@code speech-engine/}). Only launches when the working
 * directory exists; output goes to a log file. Processes we started are destroyed on {@link #stop()}.
 */
public final class SidecarLauncher {
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    private Process process;
    private String lastMessage = "";

    public synchronized boolean isRunning() {
        return process != null && process.isAlive();
    }

    public synchronized String lastMessage() {
        return lastMessage;
    }

    /** Module the sidecar command runs ({@code speech-engine/src/kotoba_speech/server.py}, {@code __main__} → uvicorn on 127.0.0.1:28765). */
    public static final String SERVER_MODULE = "src/kotoba_speech/server.py";

    /**
     * Picks the speech-engine directory: the configured one, then {@code -Dkotobacraft.speechEngine},
     * {@code $KOTOBACRAFT_SPEECH_ENGINE}, then {@code <projectRoot>/speech-engine}. The first directory that actually
     * contains {@link #SERVER_MODULE} wins; otherwise the configured path is returned unchanged (and tryStart reports it).
     */
    public static Path resolveWorkingDir(String configured, String defaultDir) {
        List<String> options = new ArrayList<>();
        options.add(configured);
        options.add(System.getProperty("kotobacraft.speechEngine"));
        options.add(System.getenv("KOTOBACRAFT_SPEECH_ENGINE"));
        options.add(defaultDir);
        for (String option : options) {
            if (option == null || option.isBlank()) continue;
            Path dir = Path.of(option.trim());
            if (Files.isRegularFile(dir.resolve(SERVER_MODULE))) return dir.toAbsolutePath().normalize();
        }
        return configured == null || configured.isBlank() ? Path.of(defaultDir) : Path.of(configured.trim());
    }

    /** Resolves the command: a relative first element that exists inside {@code workingDir} becomes absolute. */
    public static List<String> resolveCommand(Path workingDir, List<String> command) {
        List<String> cmd = new ArrayList<>(command);
        if (!cmd.isEmpty()) {
            String exe = cmd.get(0);
            // The default command names the macOS/Linux venv layout; Windows venvs keep python in Scripts\.
            if (WINDOWS && exe.replace('\\', '/').equals(".venv/bin/python")) {
                exe = ".venv/Scripts/python.exe";
                cmd.set(0, exe);
            }
            if (!new File(exe).isAbsolute() && (exe.contains("/") || exe.contains(File.separator))) {
                Path p = workingDir.resolve(exe);
                if (Files.exists(p)) cmd.set(0, p.toAbsolutePath().toString());
            }
        }
        return cmd;
    }

    public synchronized boolean tryStart(Path workingDir, List<String> command, Path logFile) {
        if (isRunning()) {
            lastMessage = "sidecar already started by KotobaCraft";
            return true;
        }
        if (workingDir == null || !Files.isDirectory(workingDir)) {
            lastMessage = "speech-engine directory not found: " + workingDir;
            return false;
        }
        if (!Files.isRegularFile(workingDir.resolve(SERVER_MODULE))) {
            lastMessage = "not a speech-engine directory (missing " + SERVER_MODULE + "): " + workingDir;
            return false;
        }
        if (command == null || command.isEmpty()) {
            lastMessage = "no sidecar command configured";
            return false;
        }
        List<String> cmd = resolveCommand(workingDir, command);
        String exe = cmd.get(0);
        if ((exe.contains("/") || exe.contains(File.separator)) && !Files.isExecutable(Path.of(exe))) {
            lastMessage = "sidecar executable missing: " + exe + " (KotobaCraft 설치 스크립트 install.sh / install.bat 을 먼저 실행하세요)";
            return false;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).directory(workingDir.toFile()).redirectErrorStream(true);
            String existing = pb.environment().get("PYTHONPATH");
            pb.environment().put("PYTHONPATH", workingDir.toAbsolutePath().resolve("src")
                    + (existing == null || existing.isEmpty() ? "" : File.pathSeparator + existing));
            pb.environment().put("PYTHONUNBUFFERED", "1");
            if (logFile != null) {
                Files.createDirectories(logFile.toAbsolutePath().getParent());
                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            }
            process = pb.start();
            lastMessage = "started sidecar: " + String.join(" ", cmd);
            return true;
        } catch (IOException e) {
            lastMessage = "failed to start sidecar: " + e.getMessage();
            return false;
        }
    }

    public synchronized void stop() {
        if (process != null) {
            process.destroy();
            process = null;
        }
    }
}
