package client;

import common.Message;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.nio.file.*;
import java.util.List;

/**
 * ClientGUI.java — Main chat window with Login, Rooms, and Typing Indicator.
 *
 * FIX: Chat window is now cleared when switching rooms so messages
 *      from Room A never appear in Room B. (Feature 12 - Chat Room System)
 */
public class ClientGUI extends JFrame {

    // ── Network config ─────────────────────────────────────────────────────
    private static final int    SERVER_PORT = 5000;
    private static final String SERVER_IP   = "127.0.0.1"; // ← Change this to PC1's IP

    // ── Core objects ───────────────────────────────────────────────────────
    private ChatClient         client;
    private ChatHistoryManager historyManager;
    private String             username;
    private String             serverIp;

    // ── Chat display ───────────────────────────────────────────────────────
    private JTextPane      chatPane;
    private StyledDocument chatDoc;

    // ── Input area ─────────────────────────────────────────────────────────
    private JTextField inputField;
    private JButton    sendButton;
    private JButton    sendFileButton;

    // ── Online users panel (right) ─────────────────────────────────────────
    private DefaultListModel<String> userListModel;
    private JList<String>            onlineUsersList;
    private JComboBox<String>        sendToCombo;

    // ── Room panel (left) ─────────────────────────────────────────────────
    private DefaultListModel<String> roomListModel;
    private JList<String>            roomJList;
    private JLabel                   currentRoomLabel;

    // ── Status bar ─────────────────────────────────────────────────────────
    private JLabel statusLabel;
    private JLabel addressLabel;
    private JPanel statusDot;

    // ── Typing indicator ───────────────────────────────────────────────────
    private JLabel  typingLabel;
    private javax.swing.Timer typingClearTimer;

    // ── Typing debounce ────────────────────────────────────────────────────
    private javax.swing.Timer typingDebounceTimer;
    private boolean           isTyping = false;

    // ── Tracks which room the chat window is currently showing ─────────────
    // null = Lobby. Used to clear the chat when the user switches rooms.
    private String currentDisplayRoom = null;

    // ── Colors ─────────────────────────────────────────────────────────────
    private static final Color COLOR_MY_MSG      = new Color(0, 100, 200);
    private static final Color COLOR_OTHER_MSG   = new Color(30, 100, 30);
    private static final Color COLOR_SYSTEM_MSG  = new Color(150, 100, 0);
    private static final Color COLOR_PRIVATE_MSG = new Color(160, 0, 160);
    private static final Color COLOR_TIMESTAMP   = new Color(130, 130, 130);
    private static final Color COLOR_ERROR       = new Color(200, 0, 0);
    private static final Color COLOR_ROOM_MSG    = new Color(0, 120, 120);

    private static final String EMOJI_HINT =
        "  Emoji: :) 😊  :( 😢  :D 😄  <3 ❤️  :fire: 🔥  :wave: 👋";

    // ── Constructor ────────────────────────────────────────────────────────
    public ClientGUI() {
        showLoginWindow();
    }

    // ══════════════════════════════════════════════════════════════════════
    // LOGIN WINDOW
    // ══════════════════════════════════════════════════════════════════════

    private void showLoginWindow() {
        JDialog loginDialog = new JDialog((Frame) null, "ChatSystem-BINI", true);
        loginDialog.setSize(400, 260);
        loginDialog.setLocationRelativeTo(null);
        loginDialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        loginDialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) { System.exit(0); }
        });

        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createEmptyBorder(20, 30, 20, 30));
        panel.setBackground(new Color(245, 247, 250));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill   = GridBagConstraints.HORIZONTAL;

        // Title
        JLabel titleLabel = new JLabel("ChatSystem Login -BINI UCLM VERSION", SwingConstants.CENTER);
        titleLabel.setFont(new Font("SansSerif", Font.BOLD, 18));
        titleLabel.setForeground(new Color(30, 90, 180));
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 2;
        panel.add(titleLabel, gbc);
        gbc.gridwidth = 1;

        // Username field
        gbc.gridx = 0; gbc.gridy = 1;
        panel.add(new JLabel("Username:"), gbc);
        JTextField usernameField = new JTextField(18);
        usernameField.setFont(new Font("SansSerif", Font.PLAIN, 13));
        gbc.gridx = 1;
        panel.add(usernameField, gbc);

        // Password field
        gbc.gridx = 0; gbc.gridy = 2;
        panel.add(new JLabel("Password:"), gbc);
        JPasswordField passwordField = new JPasswordField(18);
        gbc.gridx = 1;
        panel.add(passwordField, gbc);

        // Status/error label
        JLabel statusMsg = new JLabel(" ", SwingConstants.CENTER);
        statusMsg.setFont(new Font("SansSerif", Font.ITALIC, 12));
        statusMsg.setForeground(Color.RED);
        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2;
        panel.add(statusMsg, gbc);
        gbc.gridwidth = 1;

        // Buttons
        JButton loginBtn  = new JButton("Login");
        JButton cancelBtn = new JButton("Cancel");
        loginBtn.setBackground(new Color(0, 120, 215));
        loginBtn.setForeground(Color.WHITE);
        loginBtn.setOpaque(true);
        loginBtn.setBorderPainted(false);
        loginBtn.setFont(new Font("SansSerif", Font.BOLD, 13));

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
        btnPanel.setOpaque(false);
        btnPanel.add(loginBtn);
        btnPanel.add(cancelBtn);
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 2;
        panel.add(btnPanel, gbc);

        loginDialog.add(panel);

        // ── Login action ───────────────────────────────────────────────────
        Runnable doLogin = () -> {
            String user = usernameField.getText().trim().toLowerCase();
            String pass = new String(passwordField.getPassword());

            if (user.isEmpty()) {
                statusMsg.setText("Please enter your username.");
                return;
            }
            if (pass.isEmpty()) {
                statusMsg.setText("Please enter your password.");
                return;
            }

            statusMsg.setForeground(new Color(0, 130, 0));
            statusMsg.setText("Connecting to " + SERVER_IP + "...");
            loginBtn.setEnabled(false);

            new Thread(() -> {
                try {
                    client = new ChatClient(SERVER_IP, SERVER_PORT);
                    client.openConnection();
                    boolean ok = client.login(user, pass);

                    SwingUtilities.invokeLater(() -> {
                        if (ok) {
                            serverIp = SERVER_IP;
                            username = user;
                            historyManager = new ChatHistoryManager(username);
                            loginDialog.removeWindowListener(
                                loginDialog.getWindowListeners()[0]);
                            loginDialog.dispose();
                            buildAndShowMainWindow();
                        } else {
                            statusMsg.setForeground(Color.RED);
                            statusMsg.setText("Invalid username or password.");
                            loginBtn.setEnabled(true);
                            passwordField.setText("");
                        }
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> {
                        statusMsg.setForeground(Color.RED);
                        statusMsg.setText("Cannot connect to " + SERVER_IP + ":" + SERVER_PORT);
                        loginBtn.setEnabled(true);
                    });
                }
            }, "LoginThread").start();
        };

        loginBtn.addActionListener(e -> doLogin.run());
        passwordField.addActionListener(e -> doLogin.run());
        usernameField.addActionListener(e -> passwordField.requestFocus());
        cancelBtn.addActionListener(e -> System.exit(0));

        loginDialog.setVisible(true);
    }

    // ══════════════════════════════════════════════════════════════════════
    // MAIN CHAT WINDOW
    // ══════════════════════════════════════════════════════════════════════

    private void buildAndShowMainWindow() {
        setTitle("ChatSystem — " + username + "  |  Lobby");
        setSize(1100, 680);
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (client != null && client.isConnected()) client.disconnect();
                System.exit(0);
            }
        });

        setLayout(new BorderLayout(4, 4));

        JLabel hintLabel = new JLabel(EMOJI_HINT);
        hintLabel.setFont(new Font("SansSerif", Font.PLAIN, 11));
        hintLabel.setForeground(Color.GRAY);
        hintLabel.setBorder(BorderFactory.createEmptyBorder(1, 5, 1, 5));

        JPanel northWrapper = new JPanel(new BorderLayout());
        northWrapper.add(buildStatusBar(), BorderLayout.NORTH);
        northWrapper.add(hintLabel,        BorderLayout.SOUTH);

        add(northWrapper,       BorderLayout.NORTH);
        add(buildRoomPanel(),   BorderLayout.WEST);
        add(buildChatPanel(),   BorderLayout.CENTER);
        add(buildRightPanel(),  BorderLayout.EAST);
        add(buildInputPanel(),  BorderLayout.SOUTH);

        registerClientCallbacks();
        setConnectionStatus(true);
        client.requestRoomList();
        loadAndDisplayHistory();

        setVisible(true);
    }

    // ══════════════════════════════════════════════════════════════════════
    // ROOM PANEL (left side)
    // ══════════════════════════════════════════════════════════════════════

    private JPanel buildRoomPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setPreferredSize(new Dimension(170, 0));
        panel.setBorder(BorderFactory.createEmptyBorder(5, 5, 5, 3));
        panel.setBackground(new Color(240, 243, 248));

        currentRoomLabel = new JLabel("📍 Lobby");
        currentRoomLabel.setFont(new Font("SansSerif", Font.BOLD, 12));
        currentRoomLabel.setForeground(new Color(0, 90, 180));
        currentRoomLabel.setBorder(BorderFactory.createEmptyBorder(2, 4, 4, 4));

        roomListModel = new DefaultListModel<>();
        roomJList     = new JList<>(roomListModel);
        roomJList.setFont(new Font("SansSerif", Font.PLAIN, 12));
        roomJList.setBackground(Color.WHITE);
        roomJList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        JScrollPane roomScroll = new JScrollPane(roomJList);
        roomScroll.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Chat Rooms",
            javax.swing.border.TitledBorder.LEFT,
            javax.swing.border.TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 11)));

        JButton joinBtn   = new JButton("Join");
        JButton createBtn = new JButton("+ New");
        JButton leaveBtn  = new JButton("Leave");

        joinBtn.setFont(new Font("SansSerif", Font.PLAIN, 11));
        createBtn.setFont(new Font("SansSerif", Font.PLAIN, 11));
        leaveBtn.setFont(new Font("SansSerif", Font.PLAIN, 11));

        // Join the selected room from the list
        joinBtn.addActionListener(e -> {
            String selected = roomJList.getSelectedValue();
            if (selected == null) {
                JOptionPane.showMessageDialog(this,
                    "Please select a room first.", "No Room Selected",
                    JOptionPane.WARNING_MESSAGE);
                return;
            }
            // Room list items look like "General (2)" — extract just the name
            String roomName = selected.split(" ")[0].trim();
            client.joinRoom(roomName);
        });

        // Create a new room and auto-join it
        createBtn.addActionListener(e -> {
            String roomName = JOptionPane.showInputDialog(
                this, "Enter new room name:", "Create Room",
                JOptionPane.PLAIN_MESSAGE);
            if (roomName != null && !roomName.trim().isEmpty()) {
                client.createRoom(roomName.trim());
            }
        });

        // Leave the current room and return to Lobby
        leaveBtn.addActionListener(e -> {
            if (client.getCurrentRoom() == null) {
                appendSystemText("You are already in the Lobby.", COLOR_SYSTEM_MSG);
                return;
            }
            client.leaveCurrentRoom();
        });

        JPanel btnRow = new JPanel(new GridLayout(1, 3, 3, 0));
        btnRow.setOpaque(false);
        btnRow.add(joinBtn);
        btnRow.add(createBtn);
        btnRow.add(leaveBtn);

        panel.add(currentRoomLabel, BorderLayout.NORTH);
        panel.add(roomScroll,       BorderLayout.CENTER);
        panel.add(btnRow,           BorderLayout.SOUTH);
        return panel;
    }

    // ── Status bar ─────────────────────────────────────────────────────────
    private JPanel buildStatusBar() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
        panel.setBackground(new Color(50, 50, 50));

        statusDot = new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                g.setColor(getBackground());
                g.fillOval(0, 0, 12, 12);
            }
        };
        statusDot.setPreferredSize(new Dimension(12, 12));
        statusDot.setOpaque(false);
        statusDot.setBackground(Color.RED);

        statusLabel = new JLabel("Disconnected");
        statusLabel.setFont(new Font("SansSerif", Font.BOLD, 13));
        statusLabel.setForeground(Color.RED);

        addressLabel = new JLabel("--");
        addressLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        addressLabel.setForeground(Color.LIGHT_GRAY);

        JLabel userLabel = new JLabel("  Logged in as: " + username);
        userLabel.setFont(new Font("SansSerif", Font.ITALIC, 12));
        userLabel.setForeground(new Color(180, 220, 255));

        panel.add(statusDot);
        panel.add(statusLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(addressLabel);
        panel.add(new JSeparator(SwingConstants.VERTICAL));
        panel.add(userLabel);
        return panel;
    }

    // ── Chat display ───────────────────────────────────────────────────────
    private JScrollPane buildChatPanel() {
        chatPane = new JTextPane();
        chatPane.setEditable(false);
        chatPane.setFont(new Font("SansSerif", Font.PLAIN, 14));
        chatPane.setBackground(new Color(252, 252, 252));
        chatPane.setMargin(new Insets(8, 8, 8, 8));
        chatDoc = chatPane.getStyledDocument();
        JScrollPane scroll = new JScrollPane(chatPane);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        return scroll;
    }

    // ── Right panel: online users + send-to selector ───────────────────────
    private JPanel buildRightPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, 5));
        panel.setBorder(BorderFactory.createEmptyBorder(5, 3, 5, 5));
        panel.setPreferredSize(new Dimension(160, 0));
        panel.setBackground(new Color(245, 245, 248));

        userListModel   = new DefaultListModel<>();
        onlineUsersList = new JList<>(userListModel);
        onlineUsersList.setFont(new Font("SansSerif", Font.PLAIN, 12));
        onlineUsersList.setBackground(Color.WHITE);
        onlineUsersList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        onlineUsersList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                String selected = onlineUsersList.getSelectedValue();
                if (selected != null && !selected.equals(username)) {
                    sendToCombo.setSelectedItem(selected);
                }
            }
        });

        JScrollPane userScroll = new JScrollPane(onlineUsersList);
        userScroll.setBorder(BorderFactory.createTitledBorder(
            BorderFactory.createEtchedBorder(), "Online Users",
            javax.swing.border.TitledBorder.LEFT,
            javax.swing.border.TitledBorder.TOP,
            new Font("SansSerif", Font.BOLD, 11)));

        JPanel sendToPanel = new JPanel(new BorderLayout(3, 3));
        sendToPanel.setBackground(new Color(245, 245, 248));
        JLabel sendToLabel = new JLabel("Send to:");
        sendToLabel.setFont(new Font("SansSerif", Font.BOLD, 11));
        sendToCombo = new JComboBox<>();
        sendToCombo.addItem("All");
        sendToCombo.setFont(new Font("SansSerif", Font.PLAIN, 11));
        sendToPanel.add(sendToLabel, BorderLayout.NORTH);
        sendToPanel.add(sendToCombo, BorderLayout.CENTER);

        panel.add(userScroll,  BorderLayout.CENTER);
        panel.add(sendToPanel, BorderLayout.SOUTH);
        return panel;
    }

    // ── Input panel (bottom) ───────────────────────────────────────────────
    private JPanel buildInputPanel() {
        JPanel wrapper = new JPanel(new BorderLayout());

        typingLabel = new JLabel(" ");
        typingLabel.setFont(new Font("SansSerif", Font.ITALIC, 11));
        typingLabel.setForeground(new Color(100, 100, 180));
        typingLabel.setBorder(BorderFactory.createEmptyBorder(1, 8, 1, 8));

        JPanel inputRow = new JPanel(new BorderLayout(5, 5));
        inputRow.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Color.LIGHT_GRAY),
            BorderFactory.createEmptyBorder(6, 8, 8, 8)));
        inputRow.setBackground(new Color(248, 248, 250));

        inputField = new JTextField();
        inputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        inputField.setToolTipText("Type a message and press Enter");
        inputField.addActionListener(e -> sendMessage());

        typingDebounceTimer = new javax.swing.Timer(2000, e -> {
            if (isTyping) {
                isTyping = false;
                client.sendTyping("STOP");
            }
        });
        typingDebounceTimer.setRepeats(false);

        inputField.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent e) {
                if (client == null || !client.isConnected()) return;
                if (!isTyping) {
                    isTyping = true;
                    client.sendTyping("START");
                }
                typingDebounceTimer.restart();
            }
        });

        sendButton = new JButton("Send ▶");
        sendButton.setFont(new Font("SansSerif", Font.BOLD, 13));
        sendButton.setBackground(new Color(0, 120, 215));
        sendButton.setForeground(Color.WHITE);
        sendButton.setFocusPainted(false);
        sendButton.setOpaque(true);
        sendButton.setBorderPainted(false);
        sendButton.setPreferredSize(new Dimension(90, 35));
        sendButton.addActionListener(e -> sendMessage());

        sendFileButton = new JButton("📎");
        sendFileButton.setFont(new Font("SansSerif", Font.PLAIN, 13));
        sendFileButton.setPreferredSize(new Dimension(48, 35));
        sendFileButton.setToolTipText("Send a file");
        sendFileButton.addActionListener(e -> sendFile());

        JPanel btnPanel = new JPanel(new GridLayout(1, 2, 4, 0));
        btnPanel.setOpaque(false);
        btnPanel.add(sendFileButton);
        btnPanel.add(sendButton);

        inputRow.add(inputField, BorderLayout.CENTER);
        inputRow.add(btnPanel,   BorderLayout.EAST);

        wrapper.add(typingLabel, BorderLayout.NORTH);
        wrapper.add(inputRow,    BorderLayout.CENTER);
        return wrapper;
    }

    // ══════════════════════════════════════════════════════════════════════
    // CALLBACKS
    // ══════════════════════════════════════════════════════════════════════

    private void registerClientCallbacks() {
        client.setOnMessageReceived(msg ->
            SwingUtilities.invokeLater(() -> displayMessage(msg)));

        client.setOnUserListUpdated(str ->
            SwingUtilities.invokeLater(() -> updateUserList(str)));

        client.setOnConnectionStatusChanged(connected ->
            SwingUtilities.invokeLater(() -> setConnectionStatus(connected)));

        client.setOnFileReceived(msg ->
            SwingUtilities.invokeLater(() -> handleIncomingFile(msg)));

        client.setOnRoomActionReceived(msg ->
            SwingUtilities.invokeLater(() -> handleRoomAction(msg)));

        client.setOnTypingReceived(msg ->
            SwingUtilities.invokeLater(() -> showTypingIndicator(msg)));
    }

    // ══════════════════════════════════════════════════════════════════════
    // ROOM HANDLING  ← FIXED SECTION
    // ══════════════════════════════════════════════════════════════════════

    private void handleRoomAction(Message msg) {
        String action = msg.getRoomAction();
        if (action == null) return;

        switch (action) {
            case "ROOM_LIST":
                // Just update the room list panel on the left — no chat change needed
                updateRoomList(msg.getContent());
                break;

            case "SUCCESS":
                String roomName = msg.getRoomName();

                // ── KEY FIX: Clear the chat window when switching rooms ──────
                // Without this, messages from the old room/lobby stay visible
                // even after joining a new room.
                clearChatWindow();

                // Update the window title and the room label on the left
                setTitle("ChatSystem — " + username + "  |  🏠 " + roomName);
                currentRoomLabel.setText("🏠 " + roomName);

                // Remember which room we are now displaying
                currentDisplayRoom = roomName;

                // Show a system message so the user knows they joined
                appendSystemText("You joined room: " + roomName, COLOR_ROOM_MSG);
                appendSystemText("── Only messages from this room appear here ──",
                    COLOR_TIMESTAMP);

                client.requestRoomList();
                break;

            case "LEAVE":
                // ── KEY FIX: Clear the chat window when returning to Lobby ───
                // Without this, room messages are still visible in the Lobby view.
                clearChatWindow();

                // Update title and room label back to Lobby
                setTitle("ChatSystem — " + username + "  |  Lobby");
                currentRoomLabel.setText("📍 Lobby");

                // Back to Lobby — no room displayed
                currentDisplayRoom = null;

                appendSystemText("You returned to the Lobby.", COLOR_SYSTEM_MSG);

                client.requestRoomList();
                break;

            default:
                break;
        }
    }

    private void updateRoomList(String roomListStr) {
        roomListModel.clear();
        if (roomListStr == null || roomListStr.trim().isEmpty()) return;
        String[] rooms = roomListStr.split("\\|");
        for (String room : rooms) {
            String[] parts = room.split(":");
            if (parts.length >= 2) {
                roomListModel.addElement(parts[0] + " (" + parts[1] + ")");
            } else if (parts.length == 1) {
                roomListModel.addElement(parts[0]);
            }
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // TYPING INDICATOR
    // ══════════════════════════════════════════════════════════════════════

    private void showTypingIndicator(Message msg) {
        String sender = msg.getSender();
        String status = msg.getContent();

        if (sender.equals(username)) return;

        if ("START".equals(status)) {
            typingLabel.setText("✏ " + sender + " is typing...");
            if (typingClearTimer != null) typingClearTimer.stop();
            typingClearTimer = new javax.swing.Timer(3000, e -> typingLabel.setText(" "));
            typingClearTimer.setRepeats(false);
            typingClearTimer.start();
        } else {
            if (typingClearTimer != null) typingClearTimer.stop();
            typingLabel.setText(" ");
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // MESSAGING
    // ══════════════════════════════════════════════════════════════════════

    private void sendMessage() {
        String text = inputField.getText().trim();
        if (text.isEmpty()) return;
        if (client == null || !client.isConnected()) {
            appendSystemText("⚠ Not connected.", COLOR_ERROR);
            return;
        }

        isTyping = false;
        typingDebounceTimer.stop();
        client.sendTyping("STOP");

        String receiver = (String) sendToCombo.getSelectedItem();
        client.sendChatMessage(text, receiver);
        inputField.setText("");
        inputField.requestFocus();
    }

    private void sendFile() {
        if (client == null || !client.isConnected()) {
            appendSystemText("⚠ Not connected.", COLOR_ERROR);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select a file to send");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
            "Supported files", "txt","pdf","jpg","jpeg","png","docx"));
        chooser.setAcceptAllFileFilterUsed(true);
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File selectedFile = chooser.getSelectedFile();
        if (selectedFile.length() / (1024 * 1024) > 10) {
            int ok = JOptionPane.showConfirmDialog(this,
                "File is large. Send anyway?", "Warning",
                JOptionPane.YES_NO_OPTION);
            if (ok != JOptionPane.YES_OPTION) return;
        }
        String receiver = (String) sendToCombo.getSelectedItem();
        new Thread(() -> {
            try {
                client.sendFile(selectedFile, receiver);
                SwingUtilities.invokeLater(() ->
                    appendSystemText("📎 Sent: " + selectedFile.getName(), COLOR_SYSTEM_MSG));
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                    appendSystemText("⚠ File send failed: " + e.getMessage(), COLOR_ERROR));
            }
        }, "FileSendThread").start();
    }

    private void handleIncomingFile(Message fileMsg) {
        if (fileMsg.getSender().equals(username)) return;
        appendSystemText("📎 " + fileMsg.getSender()
            + " is sending: " + fileMsg.getFileName(), COLOR_SYSTEM_MSG);
        JFileChooser save = new JFileChooser();
        save.setSelectedFile(new File(fileMsg.getFileName()));
        if (save.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        new Thread(() -> {
            try {
                Files.write(save.getSelectedFile().toPath(), fileMsg.getFileData());
                SwingUtilities.invokeLater(() ->
                    appendSystemText("✅ Saved: " + save.getSelectedFile().getAbsolutePath(),
                        new Color(0, 140, 0)));
            } catch (IOException e) {
                SwingUtilities.invokeLater(() ->
                    appendSystemText("⚠ Save failed: " + e.getMessage(), COLOR_ERROR));
            }
        }, "FileSaveThread").start();
    }

    // ── Display message ────────────────────────────────────────────────────
    private void displayMessage(Message msg) {
        if (msg.getType() == Message.Type.USER_LIST) return;

        String  displayLine;
        Color   textColor;
        boolean italic = false;

        switch (msg.getType()) {
            case HISTORY_LOAD:
                String[] lines = msg.getContent().split("\n");
                String label = (msg.getRoomName() != null)
                    ? "Room history — " + msg.getRoomName()
                    : "Previous session history";
                appendSystemText("── " + label
                    + " (" + lines.length + " messages) ──", COLOR_TIMESTAMP);
                for (String line : lines) appendRawText(line + "\n", Color.DARK_GRAY);
                appendSystemText("── Current session starts here ──", COLOR_TIMESTAMP);
                return;

            case SERVER_INFO:
                displayLine = "[" + msg.getTimestamp() + "] *** "
                            + msg.getContent() + " ***";
                textColor   = COLOR_SYSTEM_MSG;
                italic      = true;
                break;

            case PRIVATE:
                displayLine = "[" + msg.getTimestamp() + "] [PM] "
                            + msg.getSender() + " → " + msg.getReceiver()
                            + ": " + Message.applyEmojiSubstitutions(msg.getContent());
                textColor   = COLOR_PRIVATE_MSG;
                break;

            case FILE_TRANSFER:
                displayLine = "[" + msg.getTimestamp() + "] 📎 "
                            + msg.getSender() + " sent: " + msg.getFileName();
                textColor   = COLOR_SYSTEM_MSG;
                break;

            default: // BROADCAST
                displayLine = msg.toDisplayString();
                if (msg.getRoomName() != null) {
                    textColor = msg.getSender().equals(username)
                        ? COLOR_MY_MSG : COLOR_ROOM_MSG;
                } else {
                    textColor = msg.getSender().equals(username)
                        ? COLOR_MY_MSG : COLOR_OTHER_MSG;
                }
        }

        appendStyledText(displayLine + "\n", textColor, italic);
        historyManager.appendMessage(displayLine);
    }

    // ── User list ──────────────────────────────────────────────────────────
    private void updateUserList(String userListStr) {
        boolean isRoomList = userListStr != null
                             && userListStr.startsWith("ROOM:");

        userListModel.clear();
        String currentSel = (String) sendToCombo.getSelectedItem();
        sendToCombo.removeAllItems();
        sendToCombo.addItem("All");

        String names;
        if (isRoomList) {
            String[] parts = userListStr.split(":", 3);
            names = parts.length >= 3 ? parts[2] : "";
        } else {
            names = userListStr != null ? userListStr : "";
        }

        if (!names.isEmpty()) {
            for (String u : names.split(",")) {
                u = u.trim();
                if (!u.isEmpty()) {
                    userListModel.addElement(u);
                    if (!u.equals(username)) sendToCombo.addItem(u);
                }
            }
        }
        if (currentSel != null) sendToCombo.setSelectedItem(currentSel);
    }

    // ── Connection status ──────────────────────────────────────────────────
    private void setConnectionStatus(boolean isConnected) {
        if (isConnected) {
            statusLabel.setText("Connected");
            statusLabel.setForeground(new Color(0, 180, 0));
            statusDot.setBackground(new Color(0, 200, 0));
            addressLabel.setText(serverIp + ":" + SERVER_PORT);
            sendButton.setEnabled(true);
            sendFileButton.setEnabled(true);
        } else {
            statusLabel.setText("Disconnected");
            statusLabel.setForeground(Color.RED);
            statusDot.setBackground(Color.RED);
            sendButton.setEnabled(false);
            sendFileButton.setEnabled(false);
        }
        statusDot.repaint();
    }

    // ── Load personal history ──────────────────────────────────────────────
    private void loadAndDisplayHistory() {
        List<String> history = historyManager.loadHistory();
        if (history.isEmpty()) return;
        appendSystemText("── Personal history (" + history.size() + " messages) ──",
            COLOR_TIMESTAMP);
        for (String line : history) appendRawText(line + "\n", Color.DARK_GRAY);
        appendSystemText("── Current session starts here ──", COLOR_TIMESTAMP);
    }

    // ── Styled text helpers ────────────────────────────────────────────────
    private void appendStyledText(String text, Color color, boolean italic) {
        Style style = chatPane.addStyle("s", null);
        StyleConstants.setForeground(style, color);
        StyleConstants.setItalic(style, italic);
        StyleConstants.setFontSize(style, 14);
        StyleConstants.setFontFamily(style, "SansSerif");
        try {
            chatDoc.insertString(chatDoc.getLength(), text, style);
        } catch (BadLocationException e) {
            System.err.println("[GUI] Text insert: " + e.getMessage());
        }
        chatPane.setCaretPosition(chatDoc.getLength());
    }

    private void appendSystemText(String text, Color color) {
        appendStyledText(text + "\n", color, true);
    }

    private void appendRawText(String text, Color color) {
        appendStyledText(text, color, false);
    }

    /**
     * Clears the entire chat window.
     * Called every time the user switches rooms or returns to the Lobby,
     * so messages from Room A never bleed into Room B's view.
     */
    private void clearChatWindow() {
        try {
            // Remove all text from the chat document
            chatDoc.remove(0, chatDoc.getLength());
        } catch (BadLocationException e) {
            System.err.println("[GUI] Clear chat error: " + e.getMessage());
        }
    }

    // ── Main ───────────────────────────────────────────────────────────────
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(
                    "javax.swing.plaf.nimbus.NimbusLookAndFeel");
            } catch (Exception ignored) {}
            new ClientGUI();
        });
    }
}