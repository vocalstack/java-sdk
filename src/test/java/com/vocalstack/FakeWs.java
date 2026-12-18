package com.vocalstack;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

final class FakeWs implements AutoCloseable {
    final ServerSocket server;
    final List<Conn> conns = new CopyOnWriteArrayList<>();
    private final List<Consumer<Conn>> scripts;
    private final Thread acceptor;

    FakeWs(List<Consumer<Conn>> scripts) throws IOException {
        this.scripts = new ArrayList<>(scripts);
        this.server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        this.acceptor = new Thread(this::accept, "fake-ws");
        this.acceptor.setDaemon(true);
        this.acceptor.start();
    }

    String url(String path) {
        return "ws://127.0.0.1:" + server.getLocalPort() + path;
    }

    private void accept() {
        int n = 0;
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                Conn c = new Conn(s);
                c.handshake();
                conns.add(c);
                Consumer<Conn> script = scripts.get(Math.min(n++, scripts.size() - 1));
                Thread t = new Thread(() -> {
                    try {
                        script.accept(c);
                    } catch (RuntimeException ignored) {
                    }
                }, "fake-ws-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                return;
            }
        }
    }

    @Override
    public void close() throws IOException {
        server.close();
        for (Conn c : conns) {
            c.drop();
        }
    }

    static final class Msg {
        final int opcode;
        final byte[] payload;

        Msg(int opcode, byte[] payload) {
            this.opcode = opcode;
            this.payload = payload;
        }

        String text() {
            return new String(payload, StandardCharsets.UTF_8);
        }
    }

    static final class Conn {
        final Socket socket;
        final InputStream in;
        final OutputStream out;
        String path = "";
        Map<String, String> query = new LinkedHashMap<>();
        Map<String, String> headers = new LinkedHashMap<>();
        final ByteArrayOutputStream binary = new ByteArrayOutputStream();
        final List<String> texts = new CopyOnWriteArrayList<>();

        Conn(Socket s) throws IOException {
            this.socket = s;
            this.in = s.getInputStream();
            this.out = s.getOutputStream();
        }

        void handshake() throws IOException {
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                int b = in.read();
                if (b < 0) {
                    throw new IOException("eof");
                }
                head.append((char) b);
            }
            String[] lines = head.toString().split("\r\n");
            String target = lines[0].split(" ")[1];
            int q = target.indexOf('?');
            path = q < 0 ? target : target.substring(0, q);
            if (q >= 0) {
                for (String kv : target.substring(q + 1).split("&")) {
                    int e = kv.indexOf('=');
                    query.put(e < 0 ? kv : kv.substring(0, e), e < 0 ? "" : java.net.URLDecoder.decode(kv.substring(e + 1), StandardCharsets.UTF_8));
                }
            }
            for (int i = 1; i < lines.length; i++) {
                int c = lines[i].indexOf(':');
                if (c > 0) {
                    headers.put(lines[i].substring(0, c).trim().toLowerCase(), lines[i].substring(c + 1).trim());
                }
            }
            String key = headers.get("sec-websocket-key");
            String accept;
            try {
                accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.UTF_8)));
            } catch (Exception e) {
                throw new IOException(e);
            }
            out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
        }

        Msg read() {
            try {
                int b0 = in.read();
                int b1 = in.read();
                if (b0 < 0 || b1 < 0) {
                    return null;
                }
                int op = b0 & 0x0f;
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = (in.read() << 8) | in.read();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | in.read();
                    }
                }
                byte[] mask = (b1 & 0x80) != 0 ? in.readNBytes(4) : null;
                byte[] p = in.readNBytes((int) len);
                if (mask != null) {
                    for (int i = 0; i < p.length; i++) {
                        p[i] ^= mask[i % 4];
                    }
                }
                if (op == 2) {
                    binary.writeBytes(p);
                } else if (op == 1) {
                    texts.add(new String(p, StandardCharsets.UTF_8));
                }
                return new Msg(op, p);
            } catch (IOException e) {
                return null;
            }
        }

        int bytes() {
            return binary.size();
        }

        void until(java.util.function.Predicate<Conn> done) {
            while (!done.test(this)) {
                Msg m = read();
                if (m == null || m.opcode == 8) {
                    return;
                }
            }
        }

        boolean sawEof() {
            return texts.stream().anyMatch(t -> t.contains("\"eof\""));
        }

        void text(String s) {
            frame(1, s.getBytes(StandardCharsets.UTF_8));
        }

        void close(int code, String reason) {
            byte[] r = reason.getBytes(StandardCharsets.UTF_8);
            byte[] p = new byte[2 + r.length];
            p[0] = (byte) (code >> 8);
            p[1] = (byte) code;
            System.arraycopy(r, 0, p, 2, r.length);
            frame(8, p);
            try {
                Thread.sleep(50);
            } catch (InterruptedException ignored) {
            }
            drop();
        }

        void drop() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        synchronized void frame(int op, byte[] p) {
            try {
                ByteArrayOutputStream f = new ByteArrayOutputStream();
                f.write(0x80 | op);
                if (p.length < 126) {
                    f.write(p.length);
                } else if (p.length < 65536) {
                    f.write(126);
                    f.write(p.length >> 8);
                    f.write(p.length);
                } else {
                    f.write(127);
                    for (int i = 7; i >= 0; i--) {
                        f.write((int) ((long) p.length >> (8 * i)));
                    }
                }
                f.writeBytes(p);
                out.write(f.toByteArray());
                out.flush();
            } catch (IOException ignored) {
            }
        }
    }
}
