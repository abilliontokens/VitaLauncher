package com.tonic.launcher.util;

import com.tonic.launcher.LauncherMain;
import com.tonic.launcher.ui.SplashScreen;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class UpdateProcessor
{
    public static void process(SplashScreen splash, String tag) throws Exception
    {
        if(tag.equals(Versioning.getVitaLiteVersion())
                && Files.exists(LauncherMain.VITA_DIR.resolve("VitaLite.jar"))
                && Files.exists(LauncherMain.VITA_DIR.resolve(installedExecutableName())))
        {
            splash.setProgress(100, 70, "VitaLite " + tag + " is installed");
            return;
        }

        splash.setProgress(0, 40, "Downloading VitaLite " + tag + "...");
        download(splash, tag);
        writeVersion(tag);
        splash.setProgress(100, 70, "VitaLite " + tag + " installed");
    }

    private static void writeVersion(String tag) throws IOException {
        Path filePath = Path.of(LauncherMain.VITA_DIR.toString(), "version.txt");
        Files.createDirectories(filePath.getParent());
        Files.writeString(filePath, tag, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static void download(SplashScreen splash, String tag) throws Exception {
        String zipFileName = "VitaLite-" + tag + ".zip";
        String downloadUrl = String.format(
                "https://github.com/Tonic-Box/VitaLite/releases/download/%s/%s",
                tag, zipFileName
        );

        Files.createDirectories(LauncherMain.VITA_DIR);
        Path tempZip = Files.createTempFile("vitalite-", ".zip");

        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(downloadUrl))
                    .header("User-Agent", "VitaLite-Updater/1.0")
                    .build();

            // Download with progress tracking
            HttpResponse<InputStream> response = client.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() != 200) {
                throw new IOException("Download failed: HTTP " + response.statusCode());
            }

            long fileSize = response.headers().firstValueAsLong("Content-Length").orElse(-1);

            try (InputStream in = response.body();
                 var out = Files.newOutputStream(tempZip)) {

                byte[] buffer = new byte[8192];
                int bytesRead;
                long totalBytes = 0;
                long lastUpdate = 0;

                while ((bytesRead = in.read(buffer)) != -1) {
                    out.write(buffer, 0, bytesRead);
                    totalBytes += bytesRead;

                    // Update UI every 256KB
                    if (splash != null && (totalBytes - lastUpdate) > (256 * 1024)) {
                        // Stage progress: actual download percentage (0-100%)
                        int stagePercent = fileSize > 0 ? (int) ((totalBytes * 100) / fileSize) : 0;

                        // Overall progress: VitaLite download is 40-65% of total launcher process
                        int overallPercent = 40 + ((stagePercent * 25) / 100);

                        String statusText = String.format("Downloading VitaLite: %d/%d MB (%d%%)",
                                totalBytes / (1024 * 1024),
                                fileSize > 0 ? fileSize / (1024 * 1024) : 0,
                                stagePercent);

                        splash.setProgress(stagePercent, overallPercent, statusText);
                        lastUpdate = totalBytes;
                    }
                }
            }

            if (splash != null) {
                splash.setProgress(100, 65, "Extracting VitaLite...");
            }

            extractReleaseZip(tempZip, LauncherMain.VITA_DIR);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Download was interrupted", e);
        } finally {
            Files.deleteIfExists(tempZip);
        }
    }

    public static String installedExecutableName() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return os.contains("win") ? "vitalite.exe" : "vitalite";
    }

    public static String platformZipEntryName() {
        String os = System.getProperty("os.name", "").toLowerCase();
        String arch = System.getProperty("os.arch", "").toLowerCase();
        if (os.contains("win")) {
            return "vitalite-windows-x64.exe";
        }
        if (os.contains("mac")) {
            boolean arm64 = arch.contains("aarch64") || arch.contains("arm64");
            return arm64 ? "vitalite-macos-arm64" : "vitalite-macos-x64";
        }
        return "vitalite-linux-x64";
    }

    public static void extractReleaseZip(Path zipPath, Path targetDir) throws IOException {
        Files.createDirectories(targetDir);
        String zipExeName = platformZipEntryName();
        String installedExeName = installedExecutableName();

        try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
            ZipEntry jarEntry = zipFile.getEntry("VitaLite.jar");
            if (jarEntry == null) {
                jarEntry = zipFile.stream()
                        .filter(e -> e.getName().endsWith("VitaLite.jar"))
                        .findFirst()
                        .orElseThrow(() -> new IOException("VitaLite.jar not found in zip"));
            }
            Path jarPath = targetDir.resolve("VitaLite.jar");
            try (InputStream in = zipFile.getInputStream(jarEntry)) {
                Files.copy(in, jarPath, StandardCopyOption.REPLACE_EXISTING);
            }

            ZipEntry exeEntry = zipFile.getEntry(zipExeName);
            if (exeEntry == null) {
                exeEntry = zipFile.stream()
                        .filter(e -> e.getName().endsWith("/" + zipExeName) || e.getName().equals(zipExeName))
                        .findFirst()
                        .orElseThrow(() -> new IOException(zipExeName + " not found in zip"));
            }
            Path exePath = targetDir.resolve(installedExeName);
            try (InputStream in = zipFile.getInputStream(exeEntry)) {
                Files.copy(in, exePath, StandardCopyOption.REPLACE_EXISTING);
            }

            String os = System.getProperty("os.name", "").toLowerCase();
            if (!os.contains("win")) {
                exePath.toFile().setExecutable(true, false);
            }
            if (os.contains("mac")) {
                try {
                    new ProcessBuilder("/usr/bin/xattr", "-r", "-d", "com.apple.quarantine", exePath.toString())
                            .start()
                            .waitFor();
                } catch (Exception ignored) {
                }
            }
        }

        try (var entries = Files.list(targetDir)) {
            for (Path p : entries.toArray(Path[]::new)) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString();
                if (name.startsWith("vitalite") && !name.equals(installedExeName)) {
                    Files.deleteIfExists(p);
                }
            }
        }
    }
}