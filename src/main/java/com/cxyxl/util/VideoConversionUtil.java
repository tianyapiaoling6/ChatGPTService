package com.cxyxl.util;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Simple FFmpeg-based video conversion utility.
 *
 * Requires the ffmpeg binary to be available on PATH.
 */
public final class VideoConversionUtil {

    private static final String FFMPEG = "ffmpeg";

    private VideoConversionUtil() {
        // Utility class
    }

    /**
     * Convert a video to MP4 container using H.264 video codec and AAC audio codec.
     * Produces a streamable MP4 with +faststart.
     *
     * @param inputFilePath  input video file path
     * @param outputFilePath output mp4 file path
     * @throws IOException              if IO fails or ffmpeg isn't available
     * @throws InterruptedException     if the process is interrupted
     * @throws IllegalArgumentException if input path is invalid
     */
    public static void convertToMp4H264Aac(String inputFilePath, String outputFilePath)
            throws IOException, InterruptedException {
        convertToMp4H264Aac(inputFilePath, outputFilePath, "medium", 23, "128k", 10, TimeUnit.MINUTES);
    }

    /**
     * Convert with configurable encoding parameters.
     */
    public static void convertToMp4H264Aac(
            String inputFilePath,
            String outputFilePath,
            String preset,
            int crf,
            String audioBitrate,
            long timeout,
            TimeUnit timeoutUnit
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(inputFilePath, "inputFilePath");
        Objects.requireNonNull(outputFilePath, "outputFilePath");

        Path input = Paths.get(inputFilePath);
        if (!Files.exists(input) || !Files.isRegularFile(input)) {
            throw new IllegalArgumentException("Input file does not exist: " + inputFilePath);
        }

        Path output = Paths.get(outputFilePath);
        Path parent = output.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }

        List<String> command = new ArrayList<>();
        Collections.addAll(command,
                FFMPEG,
                "-y", // overwrite
                "-hide_banner",
                "-loglevel", "info",
                "-i", input.toAbsolutePath().toString(),
                // video
                "-c:v", "libx264",
                "-preset", preset,
                "-crf", Integer.toString(crf),
                // audio
                "-c:a", "aac",
                "-b:a", audioBitrate,
                // make mp4 streamable
                "-movflags", "+faststart",
                output.toAbsolutePath().toString()
        );

        CommandResult result = run(command, timeout, timeoutUnit);
        if (result.exitCode != 0) {
            throw new IOException("ffmpeg exited with code " + result.exitCode + "\n" + result.output);
        }
    }

    /**
     * Basic check whether ffmpeg is reachable on PATH.
     *
     * @return true if ffmpeg responds to -version
     */
    public static boolean isFfmpegAvailable() {
        try {
            CommandResult result = run(new ArrayList<String>() {{
                add(FFMPEG);
                add("-version");
            }}, 10, TimeUnit.SECONDS);
            return result.exitCode == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static CommandResult run(List<String> command, long timeout, TimeUnit unit)
            throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);

        Process process = builder.start();

        StringBuilder outputBuilder = new StringBuilder(8 * 1024);
        Runnable reader = streamToString(process.getInputStream(), outputBuilder);
        Thread ioThread = new Thread(reader, "ffmpeg-stdout-reader");
        ioThread.setDaemon(true);
        ioThread.start();

        boolean finished = process.waitFor(timeout, unit);
        if (!finished) {
            process.destroyForcibly();
            try {
                ioThread.join(TimeUnit.SECONDS.toMillis(2));
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("ffmpeg timed out after " + timeout + " " + unit);
        }

        int exit = process.exitValue();
        try {
            ioThread.join(TimeUnit.SECONDS.toMillis(2));
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return new CommandResult(exit, outputBuilder.toString());
    }

    private static Runnable streamToString(InputStream inputStream, StringBuilder out) {
        return () -> {
            try (InputStreamReader isr = new InputStreamReader(inputStream, StandardCharsets.UTF_8);
                 BufferedReader br = new BufferedReader(isr)) {
                String line;
                while ((line = br.readLine()) != null) {
                    out.append(line).append('\n');
                }
            } catch (IOException ignored) {
                // swallow IO from process streams
            }
        };
    }

    private static final class CommandResult {
        final int exitCode;
        final String output;

        CommandResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
