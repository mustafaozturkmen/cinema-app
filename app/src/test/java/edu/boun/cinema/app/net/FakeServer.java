package edu.boun.cinema.app.net;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** A tiny scriptable server that speaks PROTOCOL.md lines, for Connection tests. */
final class FakeServer implements Closeable {

    interface Handler {
        /** Return true if handled; false falls back to the standard reply. */
        boolean onLine(Client c, String line) throws IOException;
    }

    final class Client {
        final int index;
        final Socket socket;
        private final Writer w;

        Client(int index, Socket s) throws IOException {
            this.index = index;
            this.socket = s;
            this.w = new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8);
        }

        synchronized void send(String line) throws IOException {
            w.write(line + "\n");
            w.flush();
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closed
            }
        }
    }

    /** Lines received, as "clientIndex|line". */
    final BlockingQueue<String> received = new LinkedBlockingQueue<>();
    final List<Client> clients = new CopyOnWriteArrayList<>();
    final Set<String> tokens = ConcurrentHashMap.newKeySet();
    final AtomicInteger accepted = new AtomicInteger();
    volatile Handler handler = (c, l) -> false;
    volatile boolean busy;
    volatile long seq = 43;
    private final ServerSocket ss;
    private volatile boolean open = true;

    FakeServer() throws IOException {
        this(0);
    }

    FakeServer(int port) throws IOException {
        ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress("127.0.0.1", port));
        Thread t = new Thread(this::acceptLoop, "fake-acceptor");
        t.setDaemon(true);
        t.start();
    }

    int port() {
        return ss.getLocalPort();
    }

    private void acceptLoop() {
        while (open) {
            try {
                Socket s = ss.accept();
                Client c = new Client(accepted.getAndIncrement(), s);
                if (busy) {
                    c.send("BUSY");
                    c.close();
                    continue;
                }
                clients.add(c);
                Thread t = new Thread(() -> serve(c), "fake-client-" + c.index);
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Client c) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(c.socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) {
                received.add(c.index + "|" + line);
                if (!handler.onLine(c, line)) standard(c, line);
            }
        } catch (IOException ignored) {
            // client gone
        } finally {
            clients.remove(c);
        }
    }

    static String states(String overrides) {
        char[] st = new char[88];
        Arrays.fill(st, 'F');
        SeatPlan p = SeatPlan.parse(Protocol.DEFAULT_PLAN);
        if (!overrides.isEmpty()) {
            for (String kv : overrides.split(",")) {
                String[] x = kv.split("=");
                st[p.indexOf(x[0])] = x[1].charAt(0);
            }
        }
        return new String(st);
    }

    void standard(Client c, String line) throws IOException {
        String[] p = line.split(" ");
        String id = p.length > 1 ? p[1] : "-";
        switch (p[0]) {
            case "LOGIN":
                tokens.add("tok" + p[2]);
                c.send("OK " + id + " tok" + p[2]);
                break;
            case "RESUME":
                c.send(tokens.contains(p[2]) ? "OK " + id + " " + p[2].substring(3) : "ERR " + id + " UNAUTHORIZED");
                break;
            case "MOVIES":
                c.send("OK " + id + " m1:Northbound:Arctic%20drama:118:northbound,m2:Paper%20Moons:Animation:92:paper-moons");
                break;
            case "SHOWTIMES":
                c.send("OK " + id + " st1:1765049400000:2:62:88");
                break;
            case "SUBSCRIBE":
                c.send("OK " + id + " " + seq + " " + Protocol.DEFAULT_PLAN + " " + states(""));
                break;
            case "HOLD":
                c.send("OK " + id + " h42 30000");
                break;
            case "CONFIRM":
                c.send("OK " + id + " b18");
                break;
            case "MYBOOKINGS":
                c.send("OK " + id + " b18:st1:E6;E7");
                break;
            default:
                c.send("OK " + id);
        }
    }

    /** Sends a line to every connected client. */
    void push(String line) throws IOException {
        for (Client c : clients) c.send(line);
    }

    void dropClients() {
        for (Client c : clients) c.close();
    }

    /** Waits for a received line starting with prefix (ignores the client index). */
    String await(String prefix, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (true) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) throw new AssertionError("server never got " + prefix);
            String s = received.poll(left, TimeUnit.MILLISECONDS);
            if (s == null) throw new AssertionError("server never got " + prefix);
            String line = s.substring(s.indexOf('|') + 1);
            if (line.startsWith(prefix)) return line;
        }
    }

    @Override
    public void close() {
        open = false;
        try {
            ss.close();
        } catch (IOException ignored) {
            // closed
        }
        dropClients();
    }
}
