package server;

import common.Message;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * ChatServer.java — Fixed version.
 *
 * BUG FIXES:
 *   1. joinRoom() now sends SUCCESS before HISTORY_LOAD (with a short delay).
 *      Previously history arrived before SUCCESS, then SUCCESS cleared the
 *      window and wiped the history. Now: clear first, then load history.
 *
 *   2. broadcastUserList() sends the correct list per client:
 *      - Lobby clients get the full global user list
 *      - Room clients get their room-specific member list
 *
 *   3. broadcastToLobby() — lobby chat only goes to Lobby clients.
 *
 *   4. Lobby history re-sent when user leaves a room back to Lobby.
 *
 *   5. History on first connect is delayed 300ms so client listener
 *      is fully ready before history arrives.
 */
public class ChatServer {

    private final int port;
    private ServerSocket serverSocket;
    private boolean      running = false;

    // username → ClientHandler (only authenticated clients are here)
    private final ConcurrentHashMap<String, ClientHandler> connectedClients
            = new ConcurrentHashMap<>();

    // roomName → ChatRoom
    private final ConcurrentHashMap<String, ChatRoom> chatRooms
            = new ConcurrentHashMap<>();

    // Shared group history (lobby messages)
    private final GroupHistoryManager groupHistory = new GroupHistoryManager();

    // Validates username + password before allowing chat
    private final UserAccountManager accountManager = new UserAccountManager();

    private Consumer<String> onLogMessage;
    private Runnable         onClientUpdate;
    private Runnable         onRoomUpdate;

    public ChatServer(int port) {
        this.port = port;
        createDefaultRooms();
    }

    // ── Callbacks ──────────────────────────────────────────────────────────
    public void setOnLogMessage(Consumer<String> cb)  { this.onLogMessage  = cb; }
    public void setOnClientUpdate(Runnable cb)         { this.onClientUpdate = cb; }
    public void setOnRoomUpdate(Runnable cb)           { this.onRoomUpdate   = cb; }

    // ── Start / Stop ───────────────────────────────────────────────────────
    public void start() {
        running = true;
        Thread serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(port);
                log("Server started on port " + port);
                log("Accounts loaded: " + accountManager.getAccountCount());
                log("Default rooms created: " + chatRooms.keySet());
                log("Waiting for clients...");

                while (running) {
                    Socket clientSocket = serverSocket.accept();
                    log("New connection from " + clientSocket.getInetAddress());
                    ClientHandler handler = new ClientHandler(clientSocket, this);
                    Thread t = new Thread(handler);
                    t.setDaemon(true);
                    t.start();
                }
            } catch (IOException e) {
                if (running) log("Server error: " + e.getMessage());
            }
        }, "ServerAcceptThread");
        serverThread.setDaemon(true);
        serverThread.start();
    }

    public void stop() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException e) {
            log("Error stopping server: " + e.getMessage());
        }
    }

    // ── Default rooms ──────────────────────────────────────────────────────
    private void createDefaultRooms() {
        chatRooms.put("General", new ChatRoom("General", "Server"));
        chatRooms.put("Random",  new ChatRoom("Random",  "Server"));
        chatRooms.put("Study",   new ChatRoom("Study",   "Server"));
    }

    // ── Authentication ─────────────────────────────────────────────────────
    public boolean validateLogin(String username, String password) {
        return accountManager.validateLogin(username, password);
    }

    // ── Client registration (after successful login) ───────────────────────
    public synchronized boolean registerClient(String username,
                                               ClientHandler handler) {
        if (connectedClients.containsKey(username)) return false;
        connectedClients.put(username, handler);
        log("'" + username + "' joined. Total: " + connectedClients.size());

        broadcastSystemMessage(username + " has joined the chat!");
        broadcastUserList();

        // Push the user list directly to the new client immediately
        sendUserListToClient(handler);

        if (onClientUpdate != null) onClientUpdate.run();

        // Send lobby history LAST on a short delay so the client's
        // listener thread and GUI callbacks are fully ready to receive it.
        // Sending too early means it arrives before the GUI is set up
        // and the history silently gets dropped.
        new Thread(() -> {
            try { Thread.sleep(300); } catch (InterruptedException ignored) {}
            sendGroupHistoryToClient(handler);
        }, "LobbyHistoryDeliveryThread").start();

        return true;
    }

    public synchronized void unregisterClient(String username) {
        if (username == null) return;
        ClientHandler handler = connectedClients.get(username);

        if (handler != null) {
            String roomName = handler.getCurrentRoom();
            if (roomName != null) {
                ChatRoom room = chatRooms.get(roomName);
                if (room != null && room.hasMember(handler)) {
                    room.removeMember(handler);
                    String time = nowTime();
                    room.announceToRoom(username + " has left the room.", time);
                    sendRoomUserList(room);
                    broadcastRoomList();
                }
            }
        }

        connectedClients.remove(username);
        log("'" + username + "' left. Total: " + connectedClients.size());
        broadcastSystemMessage(username + " has left the chat.");
        broadcastUserList();
        if (onClientUpdate != null) onClientUpdate.run();
        if (onRoomUpdate   != null) onRoomUpdate.run();
    }

    // ── Message routing ────────────────────────────────────────────────────
    public void routeMessage(Message message) {
        switch (message.getType()) {

            case BROADCAST:
                if (message.getRoomName() != null
                        && !message.getRoomName().isEmpty()) {
                    // Message belongs to a room — route it there only
                    routeRoomBroadcast(message);
                } else {
                    // Lobby broadcast — save to history and send ONLY to
                    // clients who are NOT inside a room.
                    groupHistory.appendMessage(message.toDisplayString());
                    broadcastToLobby(message);
                    log("[LOBBY] " + message.getSender()
                            + ": " + message.getContent());
                }
                break;

            case PRIVATE:
                sendPrivateMessage(message);
                break;

            case FILE_TRANSFER:
                String fileReceiver = message.getReceiver();
                if (fileReceiver == null || fileReceiver.equals("All")) {
                    ClientHandler senderHandler =
                            connectedClients.get(message.getSender());
                    String senderRoom = (senderHandler != null)
                            ? senderHandler.getCurrentRoom() : null;
                    if (senderRoom != null) {
                        ChatRoom room = chatRooms.get(senderRoom);
                        if (room != null) {
                            room.broadcastToRoom(message);
                        } else {
                            broadcastToLobby(message);
                        }
                    } else {
                        broadcastToLobby(message);
                    }
                } else {
                    sendPrivateMessage(message);
                }
                log("[FILE] " + message.getSender()
                        + " sent: " + message.getFileName());
                break;

            case ROOM_ACTION:
                handleRoomAction(message);
                break;

            case TYPING:
                handleTypingIndicator(message);
                break;

            case SERVER_INFO:
                if ("REQUEST_USER_LIST".equals(message.getContent())) {
                    ClientHandler requester =
                            connectedClients.get(message.getSender());
                    if (requester != null) {
                        sendUserListToClient(requester);
                    }
                }
                break;

            default:
                log("Unknown message type: " + message.getType());
        }
    }

    // ── Room broadcast ─────────────────────────────────────────────────────
    private void routeRoomBroadcast(Message message) {
        String roomName = message.getRoomName();
        ChatRoom room   = chatRooms.get(roomName);
        if (room == null) {
            sendErrorToClient(message.getSender(),
                    "Room '" + roomName + "' does not exist.");
            return;
        }
        room.broadcastToRoom(message);
        log("[" + roomName + "] " + message.getSender()
                + ": " + message.getContent());
    }

    // ── Room action handler ────────────────────────────────────────────────
    private void handleRoomAction(Message message) {
        String action   = message.getRoomAction();
        String roomName = message.getContent();
        String sender   = message.getSender();
        ClientHandler senderHandler = connectedClients.get(sender);
        if (senderHandler == null) return;

        switch (action) {

            case "CREATE":
                if (roomName == null || roomName.trim().isEmpty()) {
                    sendErrorToClient(sender, "Room name cannot be empty.");
                    return;
                }
                roomName = roomName.trim();
                if (chatRooms.containsKey(roomName)) {
                    sendErrorToClient(sender,
                            "Room '" + roomName + "' already exists.");
                    return;
                }
                ChatRoom newRoom = new ChatRoom(roomName, sender);
                chatRooms.put(roomName, newRoom);
                log("Room created: '" + roomName + "' by " + sender);
                broadcastRoomList();
                if (onRoomUpdate != null) onRoomUpdate.run();
                // Automatically join the room after creating it
                joinRoom(senderHandler, sender, roomName);
                break;

            case "JOIN":
                if (!chatRooms.containsKey(roomName)) {
                    sendErrorToClient(sender,
                            "Room '" + roomName + "' does not exist.");
                    return;
                }
                joinRoom(senderHandler, sender, roomName);
                break;

            case "LEAVE":
                leaveRoom(senderHandler, sender, roomName);
                break;

            case "LIST":
                sendRoomListToClient(senderHandler);
                break;

            default:
                log("Unknown room action: " + action);
        }
    }

    /**
     * FIX: Send SUCCESS first, then history after a short delay.
     *
     * Old order (broken):
     *   1. Send HISTORY_LOAD  ← history displays
     *   2. Send SUCCESS       ← GUI clears the window, wiping the history!
     *
     * New order (fixed):
     *   1. Send SUCCESS       ← GUI clears window and sets up the room view
     *   2. Wait 200ms
     *   3. Send HISTORY_LOAD  ← history displays in the already-cleared room
     */
    private void joinRoom(ClientHandler handler,
                          String username, String roomName) {
        ChatRoom newRoom = chatRooms.get(roomName);
        if (newRoom == null) return;

        // Step 1: Leave previous room cleanly
        String previousRoomName = handler.getCurrentRoom();
        if (previousRoomName != null
                && !previousRoomName.equals(roomName)) {
            ChatRoom previousRoom = chatRooms.get(previousRoomName);
            if (previousRoom != null && previousRoom.hasMember(handler)) {
                previousRoom.removeMember(handler);
                previousRoom.announceToRoom(
                        username + " has left the room.", nowTime());
                sendRoomUserList(previousRoom);
            }
        }

        // Step 2: Guard — already in this room
        if (newRoom.hasMember(handler)) {
            sendJoinSuccess(handler, username, roomName, newRoom);
            return;
        }

        // Step 3: Add to new room
        newRoom.addMember(handler);
        handler.setCurrentRoom(roomName);
        log(username + " joined room: " + roomName);

        // Step 4: Send SUCCESS first so the GUI clears and sets up the
        // room view BEFORE history arrives. Previously history was sent
        // first and then SUCCESS cleared the window, wiping the history.
       sendJoinSuccess(handler, username, roomName, newRoom);

// Small delay so the client GUI finishes processing SUCCESS
// (clears chat, sets room label) before history arrives.
final String roomNameFinal = roomName;
final List<String> history = newRoom.getHistory();
if (!history.isEmpty()) {
    new Thread(() -> {
        try { Thread.sleep(200); } catch (InterruptedException ignored) {}
        String historyContent = String.join("\n", history);
        Message histMsg = new Message(
                Message.Type.HISTORY_LOAD,
                "Server", username, historyContent);
        histMsg.setRoomName(roomNameFinal);
        handler.sendMessage(histMsg);
    }, "RoomHistoryDeliveryThread").start();
}

        // Step 7: Update room member lists and room list counts
        sendRoomUserList(newRoom);
        broadcastRoomList();
        if (onRoomUpdate != null) onRoomUpdate.run();
    }

    private void sendJoinSuccess(ClientHandler handler, String username,
                                 String roomName, ChatRoom room) {
        Message successMsg = new Message(
                Message.Type.ROOM_ACTION,
                "Server", username, roomName);
        successMsg.setRoomAction("SUCCESS");
        successMsg.setRoomName(roomName);
        handler.sendMessage(successMsg);
    }

    private void leaveRoom(ClientHandler handler,
                           String username, String roomName) {
        ChatRoom room = chatRooms.get(roomName);
        if (room == null || !room.hasMember(handler)) return;

        room.removeMember(handler);
        handler.setCurrentRoom(null);
        log(username + " left room: " + roomName);

        room.announceToRoom(username + " has left the room.", nowTime());

        // Tell the leaving client they successfully left
        Message leaveConfirm = new Message(
                Message.Type.ROOM_ACTION,
                "Server", username, roomName);
        leaveConfirm.setRoomAction("LEAVE");
        leaveConfirm.setRoomName(roomName);
        handler.sendMessage(leaveConfirm);

        sendRoomUserList(room);
        broadcastRoomList();

        // Client returned to Lobby — push full user list immediately
        sendUserListToClient(handler);

        // Re-send lobby history so the client can read old lobby messages
        // after returning from a room (GUI clears chat on room switch).
        sendGroupHistoryToClient(handler);

        if (onRoomUpdate != null) onRoomUpdate.run();
    }

    // ── Typing indicator ───────────────────────────────────────────────────
    private void handleTypingIndicator(Message message) {
        String sender   = message.getSender();
        String roomName = message.getRoomName();

        if (roomName != null && !roomName.isEmpty()) {
            // Room typing — only send to members of that room
            ChatRoom room = chatRooms.get(roomName);
            if (room == null) return;
            for (ClientHandler member : room.getMembers()) {
                if (!member.getUsername().equals(sender)) {
                    member.sendMessage(message);
                }
            }
        } else {
            // Lobby typing — only send to lobby clients
            for (Map.Entry<String, ClientHandler> entry
                    : connectedClients.entrySet()) {
                if (!entry.getKey().equals(sender)
                        && entry.getValue().getCurrentRoom() == null) {
                    entry.getValue().sendMessage(message);
                }
            }
        }
    }

    // ── Broadcast helpers ──────────────────────────────────────────────────

    /**
     * Sends to ALL connected clients regardless of room.
     * Used for system join/leave announcements only.
     */
    private void broadcastToAll(Message message) {
        for (ClientHandler handler : connectedClients.values()) {
            handler.sendMessage(message);
        }
    }

    /**
     * Sends ONLY to clients currently in the Lobby (currentRoom == null).
     * Used for lobby chat messages so users inside rooms don't see them.
     */
    private void broadcastToLobby(Message message) {
        for (ClientHandler handler : connectedClients.values()) {
            if (handler.getCurrentRoom() == null) {
                handler.sendMessage(message);
            }
        }
    }

    private void sendPrivateMessage(Message message) {
        String receiverName = message.getReceiver();
        String senderName   = message.getSender();
        ClientHandler receiverHandler = connectedClients.get(receiverName);
        ClientHandler senderHandler   = connectedClients.get(senderName);

        if (receiverHandler == null) {
            sendErrorToClient(senderName,
                    "User '" + receiverName + "' is not online.");
            return;
        }
        receiverHandler.sendMessage(message);
        if (senderHandler != null && !senderName.equals(receiverName)) {
            senderHandler.sendMessage(message);
        }
        log("[PRIVATE] " + senderName + " → " + receiverName);
    }

    private void broadcastSystemMessage(String text) {
        Message sysMsg = new Message(
                Message.Type.SERVER_INFO, "Server", null, text);
        groupHistory.appendMessage("[" + sysMsg.getTimestamp()
                + "] *** " + text + " ***");
        // System messages go to ALL clients
        broadcastToAll(sysMsg);
    }

    /**
     * Sends the correct user list to each client based on their location:
     * - Lobby clients  → full global user list
     * - Room clients   → their room's member list
     *
     * This fixes the Online Users panel being empty in the Lobby when a
     * room update fires and overwrites the global list.
     */
    private void broadcastUserList() {
        Set<String> unique = new LinkedHashSet<>(connectedClients.keySet());
        String globalUserList = String.join(",", unique);

        for (ClientHandler handler : connectedClients.values()) {
            if (handler.getCurrentRoom() == null) {
                // Client is in Lobby — send the full global user list
                Message listMsg = new Message(
                        Message.Type.USER_LIST, "Server",
                        handler.getUsername(), globalUserList);
                handler.sendMessage(listMsg);
            } else {
                // Client is in a room — send their room's member list
                // so their Online Users panel stays accurate for their room
                ChatRoom room = chatRooms.get(handler.getCurrentRoom());
                if (room != null) {
                    Message roomListMsg = new Message(
                            Message.Type.USER_LIST, "Server",
                            handler.getUsername(),
                            "ROOM:" + room.getName() + ":"
                                    + room.getMemberNames());
                    handler.sendMessage(roomListMsg);
                }
            }
        }
    }

    /**
     * Sends the global user list to ONE specific client immediately.
     * Called right after registerClient() and when returning from a room.
     */
    private void sendUserListToClient(ClientHandler handler) {
        Set<String> unique = new LinkedHashSet<>(connectedClients.keySet());
        String userList = String.join(",", unique);
        Message listMsg = new Message(
                Message.Type.USER_LIST, "Server",
                handler.getUsername(), userList);
        handler.sendMessage(listMsg);
    }

    /** Sends the list of all rooms to every connected client. */
    private void broadcastRoomList() {
        String payload = buildRoomListPayload();
        Message roomListMsg = new Message(
                Message.Type.ROOM_ACTION, "Server", null, payload);
        roomListMsg.setRoomAction("ROOM_LIST");
        broadcastToAll(roomListMsg);
    }

    /** Sends the room list to one specific client only. */
    private void sendRoomListToClient(ClientHandler handler) {
        String payload = buildRoomListPayload();
        Message roomListMsg = new Message(
                Message.Type.ROOM_ACTION, "Server",
                handler.getUsername(), payload);
        roomListMsg.setRoomAction("ROOM_LIST");
        handler.sendMessage(roomListMsg);
    }

    private String buildRoomListPayload() {
        StringBuilder sb = new StringBuilder();
        for (ChatRoom room : chatRooms.values()) {
            if (sb.length() > 0) sb.append("|");
            sb.append(room.getName()).append(":")
              .append(room.getMemberCount());
        }
        return sb.toString();
    }

    /**
     * Sends room-specific member list only to members of that room.
     * Format: "ROOM:RoomName:alice,bob"
     */
    private void sendRoomUserList(ChatRoom room) {
        String memberNames = room.getMemberNames();
        Message userListMsg = new Message(
                Message.Type.USER_LIST, "Server", null,
                "ROOM:" + room.getName() + ":" + memberNames);
        for (ClientHandler member : room.getMembers()) {
            member.sendMessage(userListMsg);
        }
    }

    /**
     * Sends lobby group history to one client.
     * Called on first connect (with delay) AND when returning from a room.
     */
    private void sendGroupHistoryToClient(ClientHandler handler) {
        List<String> history = groupHistory.loadHistory();
        if (history.isEmpty()) return;
        String historyContent = String.join("\n", history);
        Message historyMsg = new Message(
                Message.Type.HISTORY_LOAD, "Server",
                handler.getUsername(), historyContent);
        handler.sendMessage(historyMsg);
    }

    private void sendErrorToClient(String username, String errorText) {
        ClientHandler handler = connectedClients.get(username);
        if (handler == null) return;
        handler.sendMessage(new Message(
                Message.Type.SERVER_INFO, "Server", username,
                "⚠ " + errorText));
    }

    private String nowTime() {
        return java.time.LocalTime.now().format(
                java.time.format.DateTimeFormatter.ofPattern("hh:mm a"));
    }

    // ── Admin GUI getters ──────────────────────────────────────────────────
    public List<String> getConnectedUsernames() {
        return new ArrayList<>(connectedClients.keySet());
    }

    public List<String> getActiveThreadNames() {
        List<String> names = new ArrayList<>();
        for (Map.Entry<String, ClientHandler> entry
                : connectedClients.entrySet()) {
            names.add(entry.getValue().getThreadName()
                    + " handles " + entry.getKey());
        }
        return names;
    }

    public List<String> getRoomSummaries() {
        List<String> list = new ArrayList<>();
        for (ChatRoom room : chatRooms.values()) {
            list.add(room.getName()
                    + "  [" + room.getMemberCount() + " online]");
        }
        return list;
    }

    public int getPort() { return port; }
    public UserAccountManager getAccountManager() { return accountManager; }

    void log(String message) {
        System.out.println("[Server] " + message);
        if (onLogMessage != null) onLogMessage.accept(message);
    }
}
