package com.foobnix.desktop;

import com.foobnix.drive.webdav.DeskWebDav;
import com.foobnix.drive.webdav.NextcloudLogin;
import com.foobnix.drive.webdav.WebDavAccount;
import com.foobnix.trilium.DeskSecrets;

import org.json.JSONObject;

import java.awt.Window;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * Synchronizacja › Konto: the phone's WebDAV / Nextcloud account, entered here. The same server,
 * user and Librera profile as on the phone make both read and write the same "Librera" folder.
 */
final class SyncDialog {

    private SyncDialog() {
    }

    static void show(final Window owner) {
        final WebDavAccount old = WebDavAccount.get();
        final JSONObject settings = Library.settings();
        final JDialog d = Ui.dialog(owner, S.t("sync_account"));
        final JTextField url = new JTextField(old == null ? "" : old.davRoot, 36);
        url.putClientProperty("JTextField.placeholderText", "cloud.example.com");
        final JTextField user = new JTextField(old == null ? "" : old.user, 36);
        final JPasswordField password = new JPasswordField(36);
        password.putClientProperty("JTextField.placeholderText", old == null ? "" : S.t("sync_password_saved"));
        final Set<String> profiles = new LinkedHashSet<String>();
        profiles.add(settings.optString("libreraProfile", "Librera"));
        profiles.add("Librera");
        profiles.addAll(LibreraFolder.get().profiles());
        final JComboBox<String> profile = new JComboBox<String>(profiles.toArray(new String[0]));
        profile.setEditable(true);
        profile.setSelectedItem(settings.optString("libreraProfile", "Librera"));
        final JTextField device = new JTextField(settings.optString("libreraDevice", LibreraFolder.defaultDevice()), 36);
        final JLabel result = new JLabel(" ");

        final JPanel box = Ui.column();
        box.add(Ui.wrapped(S.t("sync_intro"), 460));
        box.add(Ui.label(S.t("sync_server")));
        box.add(url);
        box.add(Ui.label(S.t("sync_user")));
        box.add(user);
        box.add(Ui.label(S.t("sync_password")));
        box.add(password);
        box.add(Ui.wrapped(DeskSecrets.available() ? S.t("sync_password_wallet") : S.t("token_session_only"), 460));
        box.add(Ui.label(S.t("sync_profile")));
        box.add(profile);
        box.add(Ui.label(S.t("sync_device")));
        box.add(device);
        box.add(Ui.wrapped(S.t("sync_folder", LibreraFolder.root().getPath()), 460));
        box.add(result);

        final JButton save = new JButton(S.t("sync_connect"));
        final JButton cancel = new JButton(S.t("cancel"));
        final JButton signOut = new JButton(S.t("sync_sign_out"));
        signOut.setEnabled(old != null);
        cancel.addActionListener(e -> d.dispose());
        signOut.addActionListener(e -> {
            WebDavAccount.clear();
            d.dispose();
        });
        save.addActionListener(e -> {
            save.setEnabled(false);
            result.setText(S.t("trilium_testing"));
            final String pass = password.getPassword().length > 0 ? new String(password.getPassword())
                    : old == null ? "" : old.password;
            new Thread(() -> {
                String message;
                boolean ok = false;
                try {
                    final WebDavAccount a = NextcloudLogin.connect(url.getText().trim(), user.getText().trim(), pass);
                    // a server already holding a "Librera" folder from the phone answers so
                    final boolean sessionOnly = !a.save();
                    settings.put("libreraProfile", String.valueOf(profile.getSelectedItem()).trim().isEmpty()
                            ? "Librera" : String.valueOf(profile.getSelectedItem()).trim());
                    settings.put("libreraDevice", device.getText().trim().isEmpty() ? LibreraFolder.defaultDevice() : device.getText().trim());
                    Library.saveSettings(settings);
                    message = S.t("sync_connected", a.display, a.isNextcloud ? "Nextcloud" : "WebDAV")
                            + (sessionOnly ? "\n" + S.t("token_session_only") : "");
                    ok = true;
                } catch (Exception ex) {
                    message = S.t("sync_failed", String.valueOf(ex.getMessage()));
                }
                final String shown = message;
                final boolean done = ok;
                SwingUtilities.invokeLater(() -> {
                    result.setText("<html>" + Ui.html(shown).replace("\n", "<br>") + "</html>");
                    save.setEnabled(true);
                    if (done) {
                        DeskWebDav.syncNow();
                        Ui.toast(owner, shown.split("\n")[0]);
                        d.dispose();
                    }
                });
            }, "WebDAV sign in").start();
        });
        final JPanel left = new JPanel();
        left.setOpaque(false);
        left.add(signOut);
        Ui.finish(d, box, save, cancel, url, left);
    }
}
