package com.tonic.launcher.util;

import com.tonic.launcher.LauncherMain;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class JVMLauncher {
    /**
     * LauncheXmxs an external JAR file in a new JVM process and exits current JVM
     *
     * @param jvmArgs     JVM arguments to pass to the java process
     * @param programArgs Arguments to pass to the main method
     * @param callback    Callback to run after launching the new process (can be null)
     */
    public static List<String> buildLaunchCommand(java.nio.file.Path vitaDir, List<String> jvmArgs, List<String> programArgs, int port) throws IOException {
        File jarFile = vitaDir.resolve("VitaLite.jar").toFile();
        if (!jarFile.exists()) {
            throw new IOException("VitaLite JAR file not found");
        }

        File exeFile = vitaDir.resolve(UpdateProcessor.installedExecutableName()).toFile();
        if (!exeFile.exists()) {
            throw new IOException("VitaLite native executable not found: " + exeFile.getAbsolutePath());
        }

        List<String> command = new ArrayList<>();
        command.add(exeFile.getAbsolutePath());
        if (jvmArgs != null) {
            for (String arg : jvmArgs) {
                if (arg != null && !arg.isEmpty()) {
                    command.add("-J" + arg);
                }
            }
        }
        command.add("-safeLaunch");
        if (programArgs != null && !programArgs.isEmpty()) {
            command.addAll(programArgs);
        }
        command.add("--launcherCom");
        command.add(String.valueOf(port));
        return command;
    }

    public static void launchExternalJar(List<String> jvmArgs, List<String> programArgs, Runnable callback) throws IOException {
        ServerSocket serverSocket = new ServerSocket(0); // Random port
        int port = serverSocket.getLocalPort();
        List<String> command = buildLaunchCommand(LauncherMain.VITA_DIR, jvmArgs, programArgs, port);
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT); // VitaLite can print to console
        processBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);  // VitaLite can print errors
        processBuilder.start();

        Thread listenerThread = new Thread(() -> {
            try (ServerSocket ss = serverSocket; // Close ServerSocket when done
                 Socket socket = ss.accept();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(socket.getInputStream()))) {

                String message = reader.readLine();
                if (message != null && message.equals("Done")) {
                    callback.run();
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }, "LauncherComThread");
        listenerThread.setDaemon(true); // Don't prevent JVM shutdown
        listenerThread.start();
    }
}