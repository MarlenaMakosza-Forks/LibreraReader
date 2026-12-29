package com.foobnix.desktop;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.foobnix.trilium.DeskWorker;

import java.awt.Window;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Librera Desktop Dev: <code>librera-desktop-dev [book]</code>. A second start with a book (Dolphin's
 * "Open with") hands it to the window already open, through a socket in the runtime folder.
 */
public final class Main {

    private static MainWindow window;

    private Main() {
    }

    public static void main(final String[] args) throws Exception {
        final List<File> files = new ArrayList<File>();
        for (String a : args) {
            if (a.startsWith("file://")) {
                files.add(new File(new java.net.URI(a)));
            } else if (!a.startsWith("-")) {
                files.add(new File(a).getAbsoluteFile());
            }
        }
        final File sock = new File(Xdg.runtime(), "instance.sock");
        if (handOver(sock, files)) {
            return;
        }
        listen(sock);
        applyTheme(Library.settings().optString("theme", "system"));
        SwingUtilities.invokeLater(() -> {
            window = new MainWindow();
            window.setVisible(true);
            if (!files.isEmpty()) {
                window.open(files.get(0));
            }
        });
        // what waits from an earlier session goes out as soon as the reader is up
        DeskWorker.start();
        // the Librera folder with the phone's, when a WebDAV account is set
        com.foobnix.drive.webdav.DeskWebDav.start();
    }

    /** True when a running window took the files. */
    private static boolean handOver(final File sock, final List<File> files) {
        if (!sock.exists()) {
            return false;
        }
        try (SocketChannel ch = SocketChannel.open(UnixDomainSocketAddress.of(sock.toPath()))) {
            final StringBuilder msg = new StringBuilder();
            for (File f : files) {
                msg.append(f.getAbsolutePath()).append('\n');
            }
            msg.append(files.isEmpty() ? "\u0000show\n" : "");
            ch.write(ByteBuffer.wrap(msg.toString().getBytes(StandardCharsets.UTF_8)));
            return true;
        } catch (Exception e) {
            sock.delete(); // a window that is gone left it behind
            return false;
        }
    }

    private static void listen(final File sock) throws Exception {
        final ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(sock.toPath()));
        sock.deleteOnExit();
        final Thread t = new Thread(() -> {
            while (true) {
                try (SocketChannel ch = server.accept();
                     BufferedReader in = new BufferedReader(new InputStreamReader(Channels.newInputStream(ch), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = in.readLine()) != null) {
                        final String path = line;
                        SwingUtilities.invokeLater(() -> {
                            if (window == null) {
                                return;
                            }
                            window.toFront();
                            window.requestFocus();
                            if (!path.startsWith("\u0000")) {
                                window.open(new File(path));
                            }
                        });
                    }
                } catch (Exception e) {
                    if (!server.isOpen()) {
                        return;
                    }
                }
            }
        }, "instance");
        t.setDaemon(true);
        t.start();
    }

    // ---- look ----

    /** Whether KDE's colours are dark: the window background of kdeglobals. */
    static boolean systemDark() {
        final File f = new File(System.getProperty("user.home"), ".config/kdeglobals");
        try {
            boolean inWindow = false;
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                if (line.startsWith("[")) {
                    inWindow = line.equals("[Colors:Window]");
                } else if (inWindow && line.startsWith("BackgroundNormal=")) {
                    final String[] c = line.substring(17).split(",");
                    final double lum = 0.299 * Integer.parseInt(c[0].trim()) + 0.587 * Integer.parseInt(c[1].trim())
                            + 0.114 * Integer.parseInt(c[2].trim());
                    return lum < 128;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    static boolean isDark(final String theme) {
        return "dark".equals(theme) || "system".equals(theme) && systemDark();
    }

    static void applyTheme(final String theme) {
        UIManager.put("Component.focusWidth", 1);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("Component.accentColor", new java.awt.Color(0x3949AB));
        if (isDark(theme)) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
    }

    // ---- KDE's own file dialogs when there are, Swing's when not ----

    static File pickFile(final Window owner) {
        final String start = Library.settings().optString("lastDir", System.getProperty("user.home"));
        final String filter = "Książki (*.pdf *.epub *.xps *.oxps *.cbz *.fb2 *.mobi *.xhtml *.html *.htm *.txt *.md)";
        final File f = kdialog(owner, "--getopenfilename", start, filter);
        if (f != null || kdialogExists()) {
            remember(f);
            return f;
        }
        final JFileChooser fc = new JFileChooser(start);
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("PDF, EPUB…", "pdf", "epub", "xps", "oxps", "cbz", "fb2", "mobi", "xhtml", "html", "htm", "txt", "md"));
        final File chosen = fc.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
        remember(chosen);
        return chosen;
    }

    static File pickFolder(final Window owner) {
        final String start = System.getProperty("user.home");
        final File f = kdialog(owner, "--getexistingdirectory", start, null);
        if (f != null || kdialogExists()) {
            return f;
        }
        final JFileChooser fc = new JFileChooser(start);
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        return fc.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
    }

    private static void remember(final File f) {
        if (f != null) {
            final org.json.JSONObject s = Library.settings();
            s.put("lastDir", f.getParent());
            Library.saveSettings(s);
        }
    }

    private static Boolean kdialog;

    private static boolean kdialogExists() {
        if (kdialog == null) {
            kdialog = System.getenv("LIBRERA_DESKTOP_NO_KDIALOG") == null && new File("/usr/bin/kdialog").canExecute();
        }
        return kdialog;
    }

    /** Runs kdialog while the window waits, as a modal dialog would. */
    private static File kdialog(final Window owner, final String mode, final String start, final String filter) {
        if (!kdialogExists()) {
            return null;
        }
        try {
            final List<String> cmd = new ArrayList<String>(List.of("kdialog", "--title", "Librera Desktop Dev", mode, start));
            if (filter != null) {
                cmd.add(filter);
            }
            final Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            final java.awt.SecondaryLoop wait = java.awt.Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
            final String[] out = {null};
            new Thread(() -> {
                try (OutputStream ignored = p.getOutputStream()) {
                    out[0] = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                    p.waitFor(1, TimeUnit.HOURS);
                } catch (Exception ignored) {
                }
                wait.exit();
            }, "kdialog").start();
            owner.setEnabled(false);
            try {
                wait.enter();
            } finally {
                owner.setEnabled(true);
                owner.toFront();
            }
            return p.exitValue() == 0 && out[0] != null && !out[0].isEmpty() ? new File(out[0]) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
