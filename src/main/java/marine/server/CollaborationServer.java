package marine.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.logging.Level;
import java.util.logging.Logger;
import marine.io.CatalogFile;
import marine.io.Packet;
import marine.model.Fish;
import marine.model.FishNote;
import marine.model.Role;
import marine.service.Catalog;

/** 接受 TCP 客户端并串行提交共享变更。每个会话有独立的读线程和发送队列。 */
final class CollaborationServer implements AutoCloseable {
    private static final int MAX_CLIENTS = 24;
    private static final SecureRandom PASSWORD_RANDOM = new SecureRandom();
    private final ServerSocket listener = new ServerSocket();
    private final Set<Session> sessions = new HashSet<>();
    private final List<Account> accounts = List.of(
            new Account("admin", Role.ADMIN), new Account("editor", Role.EDITOR),
            new Account("viewer", Role.VIEWER));
    private final Catalog catalog;
    private final Logger log;

    CollaborationServer(InetAddress bindAddress, int port, Catalog catalog, Logger log) throws IOException {
        this.catalog = catalog;
        this.log = log;
        try {
            listener.bind(new InetSocketAddress(bindAddress, port));
        } catch (IOException exception) {
            listener.close();
            throw exception;
        }
    }

    int port() {
        return listener.getLocalPort();
    }

    /** 将本次启动生成的登录信息显示在本机终端。 */
    void printDemoAccounts(PrintStream output) {
        output.println("本次运行的演示账号（账号 / 口令）");
        for (Account account : accounts) {
            output.println(account.name + " / " + account.password);
        }
    }

    String demoPassword(Role role) {
        return accounts.stream().filter(account -> account.role == role).findFirst().orElseThrow().password;
    }

    void serve() throws IOException {
        while (!listener.isClosed()) {
            try {
                accept(listener.accept());
            } catch (SocketException exception) {
                if (!listener.isClosed()) {
                    throw exception;
                }
            }
        }
    }

    private synchronized void accept(Socket socket) {
        Session session = new Session(socket);
        if (listener.isClosed() || sessions.size() >= MAX_CLIENTS) {
            session.closeSocket();
            return;
        }
        sessions.add(session);
        startThread(session, "server-receive-" + socket.getPort());
    }

    private synchronized void subscribe(Session session, Account account) throws IOException {
        // 初始快照先入队，再允许后续广播入队，保证登录后看到的版本单调递增。
        session.enqueue(Packet.of("WELCOME", account.role.name(), Long.toString(catalog.version()),
                CatalogFile.encode(catalog.snapshot())));
        session.account = account;
        log.log(Level.INFO, "LOGIN user={0} role={1}", new Object[]{account.name, account.role});
    }

    private synchronized void remove(Session session) {
        sessions.remove(session);
        if (session.account != null) {
            log.log(Level.INFO, "LOGOUT user={0}", session.account.name);
        }
    }

    /** 持锁完成权限检查、持久化和消息入队，Socket 写入由各会话的写线程负责。 */
    private synchronized void handle(Session session, Packet request) {
        Account account = session.account;
        String operation = request.type();
        try {
            String target;
            switch (operation) {
                case "ADD":
                case "UPDATE":
                    require(account.role.canEdit());
                    request.requireFields(1);
                    Fish draft = CatalogFile.decodeFish(Packet.decode(request.field(0)));
                    if ("ADD".equals(operation)) {
                        catalog.add(draft);
                    } else {
                        catalog.update(draft);
                    }
                    target = draft.id();
                    break;
                case "DELETE":
                    require(account.role.canManage());
                    request.requireFields(2);
                    target = request.field(0);
                    catalog.delete(target, Long.parseLong(request.field(1)));
                    break;
                case "NOTE":
                    require(account.role.canEdit());
                    request.requireFields(2);
                    target = request.field(0);
                    catalog.addNote(target, new FishNote(account.name, Instant.now(), request.field(1)));
                    break;
                case "REPLACE":
                    require(account.role.canManage());
                    request.requireFields(2);
                    // 解码失败属于导入文件错误，给用户返回具体原因。
                    catalog.replace(decodeImport(request.field(1)), Long.parseLong(request.field(0)));
                    target = "catalog";
                    break;
                case "CHAT":
                    request.requireFields(1);
                    String text = request.field(0).strip();
                    if (text.isEmpty() || text.length() > 500) {
                        throw new IllegalArgumentException("聊天消息须填写 1～500 字符");
                    }
                    broadcast(Packet.of("CHAT", account.name, Instant.now().toString(), text));
                    log.log(Level.INFO, "CHAT user={0}", account.name);
                    return;
                default:
                    throw new IllegalArgumentException("不支持该操作");
            }
            broadcast(Packet.of("STATE", Long.toString(catalog.version()), CatalogFile.encode(catalog.snapshot())));
            session.enqueue(Packet.of("OK", operation));
            log.log(Level.INFO, "{0} user={1} target={2} version={3}",
                    new Object[]{operation, account.name, target, Long.toString(catalog.version())});
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            session.enqueue(Packet.of("ERROR", operation, exception.getMessage()));
            log.log(Level.INFO, "REJECT user={0} operation={1}", new Object[]{account.name, operation});
        } catch (IOException exception) {
            session.enqueue(Packet.of("ERROR", operation, "服务器保存失败：" + exception.getMessage()));
            log.log(Level.WARNING, "SAVE_FAILED user={0} operation={1}", new Object[]{account.name, operation});
        }
    }

    private static List<Fish> decodeImport(String text) {
        try {
            return CatalogFile.decode(text);
        } catch (IOException exception) {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    private static void require(boolean permitted) {
        if (!permitted) {
            throw new IllegalArgumentException("当前角色没有此操作的权限");
        }
    }

    private void broadcast(Packet packet) {
        for (Session session : sessions) {
            if (session.account != null) {
                session.enqueue(packet);
            }
        }
    }

    private static Thread startThread(Runnable task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    @Override
    public synchronized void close() throws IOException {
        listener.close();
        for (Session session : sessions) {
            session.closeSocket();
        }
    }

    private final class Session implements Runnable {
        private final Socket socket;
        private final BlockingQueue<Packet> outgoing = new ArrayBlockingQueue<>(16);
        private Account account;

        private Session(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            Thread writer = null;
            try {
                socket.setSoTimeout(6000);
                DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
                Packet request = Packet.readFrom(input);
                Account authenticated = Account.authenticate(request, accounts);
                if (authenticated == null) {
                    log.log(Level.INFO, "LOGIN_FAILED remote={0}", socket.getInetAddress().getHostAddress());
                    Packet.of("ERROR", "LOGIN", "账号或密码错误").writeTo(output);
                    return;
                }
                subscribe(this, authenticated);
                socket.setSoTimeout(0);
                writer = startThread(() -> writePackets(output), "server-send-" + socket.getPort());
                while (!socket.isClosed()) {
                    handle(this, Packet.readFrom(input));
                }
            } catch (EOFException | SocketException exception) {
                // 正常断开与对端强制关闭共用 finally 中的清理逻辑。
            } catch (IOException | IllegalArgumentException exception) {
                log.log(Level.INFO, "CONNECTION_ENDED remote={0} reason={1}",
                        new Object[]{socket.getInetAddress().getHostAddress(), exception.getClass().getSimpleName()});
            } finally {
                closeSocket();
                if (writer != null) {
                    writer.interrupt();
                }
                remove(this);
            }
        }

        private void writePackets(DataOutputStream output) {
            try {
                while (!socket.isClosed()) {
                    outgoing.take().writeTo(output);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            } catch (IOException exception) {
                closeSocket();
            }
        }

        private void enqueue(Packet packet) {
            if (!outgoing.offer(packet)) {
                closeSocket();
            }
        }

        private void closeSocket() {
            try {
                socket.close();
            } catch (IOException exception) {
                log.log(Level.FINE, "Could not close socket", exception);
            }
        }
    }

    /** 课程演示账号。客户端只提交账号密码，角色由服务端匹配决定。 */
    private static final class Account {
        private final String name;
        private final String password;
        private final Role role;

        Account(String name, Role role) {
            this.name = name;
            this.role = role;
            byte[] randomBytes = new byte[12];
            PASSWORD_RANDOM.nextBytes(randomBytes);
            this.password = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
        }

        private static Account authenticate(Packet packet, List<Account> availableAccounts) {
            if ("LOGIN".equals(packet.type()) && packet.fields().size() == 2) {
                for (Account account : availableAccounts) {
                    if (account.name.equals(packet.field(0)) && account.password.equals(packet.field(1))) {
                        return account;
                    }
                }
            }
            return null;
        }
    }
}
