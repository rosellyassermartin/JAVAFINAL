    package server;

    import javax.swing.*;
    import javax.swing.border.TitledBorder;
    import java.awt.*;
    import java.awt.event.WindowAdapter;
    import java.awt.event.WindowEvent;
    import java.net.InetAddress;
    import java.net.NetworkInterface;
    import java.util.List;

    /**
     * ServerGUI.java — Admin monitor with Rooms panel added.
     *
     * NEW: Right panel shows all active chat rooms and member counts.
     */
    public class ServerGUI extends JFrame {

        private final ChatServer server;

        private JLabel    statusLabel;
        private JLabel    portLabel;
        private JLabel    clientCountLabel;
        private JLabel    ipAddressLabel;
        private JTextArea logArea;

        private DefaultListModel<String> userListModel;
        private DefaultListModel<String> threadListModel;
        private DefaultListModel<String> roomListModel;

        private JButton startButton;

        private static final int DEFAULT_PORT = 5000;

        public ServerGUI() {
            server = new ChatServer(DEFAULT_PORT);
            initUI();
            registerServerCallbacks();
        }

        private void initUI() {
            setTitle("Chat Server — Admin Monitor");
            setSize(1050, 640);
            setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            setLocationRelativeTo(null);

            addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    int choice = JOptionPane.showConfirmDialog(
                        ServerGUI.this, "Stop the server and exit?",
                        "Confirm Exit", JOptionPane.YES_NO_OPTION);
                    if (choice == JOptionPane.YES_OPTION) {
                        server.stop();
                        System.exit(0);
                    }
                }
            });

            setLayout(new BorderLayout(5, 5));
            add(buildStatusPanel(), BorderLayout.NORTH);
            add(buildCenterPanel(), BorderLayout.CENTER);
            add(buildButtonPanel(), BorderLayout.SOUTH);
        }

        private JPanel buildStatusPanel() {
            JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 15, 8));
            panel.setBackground(new Color(40, 40, 40));

            statusLabel = new JLabel("● Stopped");
            statusLabel.setFont(new Font("SansSerif", Font.BOLD, 14));
            statusLabel.setForeground(Color.RED);

            portLabel = new JLabel("Port: " + DEFAULT_PORT);
            portLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
            portLabel.setForeground(Color.LIGHT_GRAY);

            clientCountLabel = new JLabel("Connected: 0");
            clientCountLabel.setFont(new Font("SansSerif", Font.PLAIN, 13));
            clientCountLabel.setForeground(Color.LIGHT_GRAY);

            String detectedIp = detectLanIp();
            ipAddressLabel = new JLabel("📡 IP: " + detectedIp);
            ipAddressLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
            ipAddressLabel.setForeground(new Color(100, 220, 255));

            panel.add(statusLabel);
            panel.add(new JSeparator(SwingConstants.VERTICAL));
            panel.add(portLabel);
            panel.add(new JSeparator(SwingConstants.VERTICAL));
            panel.add(clientCountLabel);
            panel.add(new JSeparator(SwingConstants.VERTICAL));
            panel.add(ipAddressLabel);
            return panel;
        }

        private JSplitPane buildCenterPanel() {
            // ── LEFT: users + threads + rooms stacked ─────────────────────────
            JPanel leftPanel = new JPanel(new GridLayout(3, 1, 0, 4));
            leftPanel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 3));

            userListModel = new DefaultListModel<>();
            JList<String> userList = new JList<>(userListModel);
            userList.setFont(new Font("Monospaced", Font.PLAIN, 12));
            JScrollPane userScroll = new JScrollPane(userList);
            userScroll.setBorder(new TitledBorder(
                BorderFactory.createEtchedBorder(), "Connected Users",
                TitledBorder.LEFT, TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 11)));
            leftPanel.add(userScroll);

            threadListModel = new DefaultListModel<>();
            JList<String> threadList = new JList<>(threadListModel);
            threadList.setFont(new Font("Monospaced", Font.PLAIN, 12));
            JScrollPane threadScroll = new JScrollPane(threadList);
            threadScroll.setBorder(new TitledBorder(
                BorderFactory.createEtchedBorder(), "Active Threads",
                TitledBorder.LEFT, TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 11)));
            leftPanel.add(threadScroll);

            roomListModel = new DefaultListModel<>();
            JList<String> roomList = new JList<>(roomListModel);
            roomList.setFont(new Font("Monospaced", Font.PLAIN, 12));
            roomList.setBackground(new Color(240, 248, 255));
            JScrollPane roomScroll = new JScrollPane(roomList);
            roomScroll.setBorder(new TitledBorder(
                BorderFactory.createEtchedBorder(), "Chat Rooms",
                TitledBorder.LEFT, TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 11)));
            leftPanel.add(roomScroll);

            // ── RIGHT: server log ──────────────────────────────────────────────
            logArea = new JTextArea();
            logArea.setEditable(false);
            logArea.setFont(new Font("Monospaced", Font.PLAIN, 12));
            logArea.setBackground(new Color(30, 30, 30));
            logArea.setForeground(new Color(180, 255, 180));
            logArea.setMargin(new Insets(5, 5, 5, 5));

            JScrollPane logScroll = new JScrollPane(logArea);
            logScroll.setBorder(new TitledBorder(
                BorderFactory.createEtchedBorder(), "Server Log",
                TitledBorder.LEFT, TitledBorder.TOP,
                new Font("SansSerif", Font.BOLD, 11)));

            JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                                            leftPanel, logScroll);
            split.setDividerLocation(260);
            split.setResizeWeight(0.28);
            return split;
        }

        private JPanel buildButtonPanel() {
            JPanel panel = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 8));
            panel.setBackground(new Color(240, 240, 240));

            startButton = new JButton("Start Server");
            startButton.setFont(new Font("SansSerif", Font.BOLD, 13));
            startButton.setOpaque(true);
            startButton.setBorderPainted(true);
            startButton.setFocusPainted(false);
            startButton.setBackground(new Color(70, 150, 70));
            startButton.setForeground(Color.WHITE);
            startButton.setPreferredSize(new Dimension(140, 35));
            startButton.addActionListener(e -> startServer());

            JButton clearLogBtn = new JButton("Clear Log");
            clearLogBtn.setFont(new Font("SansSerif", Font.PLAIN, 12));
            clearLogBtn.setPreferredSize(new Dimension(100, 35));
            clearLogBtn.addActionListener(e -> logArea.setText(""));

            panel.add(startButton);
            panel.add(clearLogBtn);
            return panel;
        }

        private void registerServerCallbacks() {
            server.setOnLogMessage(msg ->
                SwingUtilities.invokeLater(() -> {
                    logArea.append(msg + "\n");
                    logArea.setCaretPosition(logArea.getDocument().getLength());
                })
            );
            server.setOnClientUpdate(() ->
                SwingUtilities.invokeLater(this::refreshClientLists)
            );
            server.setOnRoomUpdate(() ->
                SwingUtilities.invokeLater(this::refreshRoomList)
            );
        }

        private void startServer() {
            server.start();
            statusLabel.setText("● Running");
            statusLabel.setForeground(new Color(50, 200, 50));
            startButton.setEnabled(false);
            appendLog("Server started on port " + DEFAULT_PORT);
            appendLog("Default accounts: alice/alice123  bob/bob123  admin/admin123");
            appendLog("Clients connect to: "
                + ipAddressLabel.getText().replace("📡 IP: ", "")
                + ":" + DEFAULT_PORT);
            refreshRoomList();
        }

        private void refreshClientLists() {
            userListModel.clear();
            threadListModel.clear();
            List<String> users   = server.getConnectedUsernames();
            List<String> threads = server.getActiveThreadNames();
            for (String u : users)   userListModel.addElement("  👤 " + u);
            for (String t : threads) threadListModel.addElement("  🔧 " + t);
            clientCountLabel.setText("Connected: " + users.size());
        }

        private void refreshRoomList() {
            roomListModel.clear();
            for (String summary : server.getRoomSummaries()) {
                roomListModel.addElement("  🏠 " + summary);
            }
        }

        private void appendLog(String msg) {
            SwingUtilities.invokeLater(() -> {
                logArea.append(msg + "\n");
                logArea.setCaretPosition(logArea.getDocument().getLength());
            });
        }

        private String detectLanIp() {
            try {
                String simpleIp = InetAddress.getLocalHost().getHostAddress();
                if (!simpleIp.equals("127.0.0.1") && !simpleIp.startsWith("169.254"))
                    return simpleIp;
                var interfaces = NetworkInterface.getNetworkInterfaces();
                while (interfaces.hasMoreElements()) {
                    var iface = interfaces.nextElement();
                    if (iface.isLoopback() || !iface.isUp()) continue;
                    var addresses = iface.getInetAddresses();
                    while (addresses.hasMoreElements()) {
                        var addr = addresses.nextElement();
                        if (addr instanceof java.net.Inet4Address) {
                            String ip = addr.getHostAddress();
                            if (!ip.startsWith("127.") && !ip.startsWith("169.254"))
                                return ip;
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("[ServerGUI] IP detection: " + e.getMessage());
            }
            return "127.0.0.1";
        }

        public static void main(String[] args) {
            SwingUtilities.invokeLater(() -> {
                try {   
                    UIManager.setLookAndFeel(
                        "javax.swing.plaf.nimbus.NimbusLookAndFeel");
                } catch (Exception ignored) {}
                new ServerGUI().setVisible(true);
            });
        }
    }