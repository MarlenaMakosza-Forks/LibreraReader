package com.foobnix.desktop;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;

import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JWindow;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import javax.swing.UIManager;

/** Small pieces the windows share. */
public final class Ui {

    private Ui() {
    }

    public static JPanel column() {
        final JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(12, 16, 8, 16));
        return p;
    }

    public static JComponent left(final JComponent c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    public static JLabel label(final String text) {
        final JLabel l = new JLabel(text);
        l.setBorder(BorderFactory.createEmptyBorder(10, 0, 3, 0));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    public static JLabel wrapped(final String text, final int width) {
        final JLabel l = new JLabel("<html><div style='width:" + width + "px'>" + html(text).replace("\n", "<br>") + "</div></html>");
        l.setBorder(BorderFactory.createEmptyBorder(6, 0, 3, 0));
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    public static String html(final String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    public static JDialog dialog(final Window owner, final String title) {
        final JDialog d = new JDialog(owner, title, java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        return d;
    }

    /** Puts the content and the buttons in, Esc cancels, Enter (outside text areas) saves; shows it. */
    public static void finish(final JDialog d, final JComponent content, final JButton primary, final JButton cancel,
                              final JComponent focus, final JComponent... leftOfButtons) {
        for (Component c : content.getComponents()) {
            if (c instanceof JComponent) {
                ((JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
            }
        }
        final JPanel buttons = new JPanel(new BorderLayout());
        buttons.setBorder(BorderFactory.createEmptyBorder(8, 16, 12, 16));
        final JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        if (cancel != null) {
            right.add(cancel);
        }
        if (primary != null) {
            right.add(primary);
        }
        buttons.add(right, BorderLayout.EAST);
        for (JComponent l : leftOfButtons) {
            buttons.add(l, BorderLayout.WEST);
        }
        d.getContentPane().setLayout(new BorderLayout());
        d.getContentPane().add(content, BorderLayout.CENTER);
        d.getContentPane().add(buttons, BorderLayout.SOUTH);
        final JRootPane root = d.getRootPane();
        if (primary != null) {
            root.setDefaultButton(primary);
        }
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "cancel");
        root.getActionMap().put("cancel", action(() -> {
            if (cancel != null) {
                cancel.doClick();
            } else {
                d.dispose();
            }
        }));
        d.pack();
        d.setLocationRelativeTo(d.getOwner());
        if (focus != null) {
            d.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowOpened(java.awt.event.WindowEvent e) {
                    focus.requestFocusInWindow();
                }
            });
        }
        d.setVisible(true);
    }

    public static Action action(final Runnable r) {
        return new AbstractAction() {
            @Override public void actionPerformed(ActionEvent e) {
                r.run();
            }
        };
    }

    /** A short message over the bottom of the window that goes by itself, as a toast on the phone. */
    public static void toast(final Component owner, final String text) {
        final Window w = owner instanceof Window ? (Window) owner : javax.swing.SwingUtilities.getWindowAncestor(owner);
        if (w == null || !w.isShowing()) {
            System.err.println(text);
            return;
        }
        final JWindow t = new JWindow(w);
        t.setFocusableWindowState(false);
        final JLabel l = new JLabel(text);
        l.setOpaque(true);
        l.setBackground(new Color(0x303030));
        l.setForeground(Color.WHITE);
        l.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 14));
        t.add(l);
        t.pack();
        t.setLocation(w.getX() + (w.getWidth() - t.getWidth()) / 2, w.getY() + w.getHeight() - t.getHeight() - 56);
        t.setVisible(true);
        final Timer timer = new Timer(2800, e -> t.dispose());
        timer.setRepeats(false);
        timer.start();
        lastToast = text;
    }

    /** The last toast's text, for the window tests. */
    public static volatile String lastToast = "";

    /** A round swatch of a colour; null colour: an empty ring. */
    public static Icon swatch(final Color color, final int size) {
        return new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                final Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (color != null) {
                    g2.setColor(color);
                    g2.fillOval(x, y, size, size);
                }
                g2.setColor(UIManager.getColor("Label.disabledForeground") == null ? Color.GRAY : UIManager.getColor("Label.disabledForeground"));
                g2.drawOval(x, y, size - 1, size - 1);
                g2.dispose();
            }

            @Override public int getIconWidth() {
                return size;
            }

            @Override public int getIconHeight() {
                return size;
            }
        };
    }
}
