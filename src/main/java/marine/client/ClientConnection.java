package marine.client;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import marine.io.CatalogFile;
import marine.io.Packet;
import marine.model.Fish;
import marine.model.Role;

/** 管理一个已登录的 TCP 会话。收发均在后台线程进行，调用者负责切回界面线程。 */
public final class ClientConnection implements AutoCloseable {
    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final BlockingQueue<Packet> outgoing = new ArrayBlockingQueue<>(32);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Role role;
    private final long initialVersion;
    private final List<Fish> initialFish;
    private Thread writer;

    private ClientConnection(Socket socket, DataInputStream input, DataOutputStream output, Packet welcome)
            throws IOException {
        this.socket = socket;
        this.input = input;
        this.output = output;
        if ("ERROR".equals(welcome.type())) {
            welcome.requireFields(2);
            throw new IOException(welcome.field(1));
        }
        if (!"WELCOME".equals(welcome.type())) {
            throw new IOException("服务器未返回登录结果");
        }
        welcome.requireFields(3);
        role = Role.valueOf(welcome.field(0));
        initialVersion = Long.parseLong(welcome.field(1));
        initialFish = CatalogFile.decode(welcome.field(2));
    }

    /** 建立连接并读取首个快照。连接和登录均有超时，界面应在后台调用。 */
    public static ClientConnection connect(String host, int port, String username, String password) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), 4000);
            socket.setSoTimeout(6000);
            DataInputStream input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            DataOutputStream output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
            Packet.of("LOGIN", username, password).writeTo(output);
            ClientConnection connection = new ClientConnection(socket, input, output, Packet.readFrom(input));
            socket.setSoTimeout(0);
            return connection;
        } catch (IOException | RuntimeException exception) {
            try {
                socket.close();
            } catch (IOException closeError) {
                exception.addSuppressed(closeError);
            }
            throw exception;
        }
    }

    public Role role() { return role; }
    public long initialVersion() { return initialVersion; }
    public List<Fish> initialFish() { return initialFish; }

    /** 注册监听并开始收发。每个连接仅调用一次。 */
    public void start(Consumer<Packet> onMessage, Runnable onDisconnect) {
        writer = new Thread(() -> writePackets(onDisconnect), "client-send");
        writer.setDaemon(true);
        Thread reader = new Thread(() -> readPackets(onMessage, onDisconnect), "client-receive");
        reader.setDaemon(true);
        writer.start();
        reader.start();
    }

    /** 向后台线程提交请求。写队列已满或连接已关闭时立即报错。 */
    public void send(Packet request) throws IOException {
        if (closed.get()) {
            throw new IOException("服务器连接已关闭");
        }
        if (!outgoing.offer(request)) {
            throw new IOException("发送队列已满，请稍后重试");
        }
    }

    private void readPackets(Consumer<Packet> onMessage, Runnable onDisconnect) {
        try {
            while (!closed.get()) {
                onMessage.accept(Packet.readFrom(input));
            }
        } catch (IOException | IllegalArgumentException exception) {
            if (closeOnce()) {
                onDisconnect.run();
            }
        }
    }

    private void writePackets(Runnable onDisconnect) {
        try {
            while (!closed.get()) {
                outgoing.take().writeTo(output);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (IOException exception) {
            if (closeOnce()) {
                onDisconnect.run();
            }
        }
    }

    @Override
    public void close() {
        closeOnce();
    }

    private boolean closeOnce() {
        if (!closed.compareAndSet(false, true)) {
            return false;
        }
        try {
            socket.close();
        } catch (IOException exception) {
            // 连接已从界面摘除，关闭异常不影响离线档案。
        }
        if (writer != null) {
            writer.interrupt();
        }
        return true;
    }
}
