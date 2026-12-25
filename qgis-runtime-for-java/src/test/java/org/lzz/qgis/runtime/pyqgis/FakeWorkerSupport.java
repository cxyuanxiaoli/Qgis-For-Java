package org.lzz.qgis.runtime.pyqgis;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class FakeWorkerSupport {

    private FakeWorkerSupport() {
    }

    static List<String> command(String... extraArgs) throws Exception {
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path javaBin = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java");
        String classpath = Path.of(FakeWorkerMain.class.getProtectionDomain().getCodeSource()
                .getLocation().toURI()).toAbsolutePath().toString();
        List<String> command = new ArrayList<>();
        command.add(javaBin.toString());
        command.add("-cp");
        command.add(classpath);
        command.add(FakeWorkerMain.class.getName());
        command.addAll(List.of(extraArgs));
        return command;
    }
}
