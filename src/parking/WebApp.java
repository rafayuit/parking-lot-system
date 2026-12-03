package parking;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.awt.Desktop;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.Duration;
import java.security.GeneralSecurityException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Local browser interface backed by the same parking and billing classes. */
public final class WebApp {
    private final ParkingLot lot;
    private final AttendantAuth auth;
    private final Map<String, Session> sessions = new HashMap<>();
    private int failedLogins;
    private Instant blockedUntil = Instant.MIN;

    private WebApp(ParkingLot lot, AttendantAuth auth) {
        this.lot = lot;
        this.auth = auth;
    }

    private static final class Session {
        final String csrf = UUID.randomUUID().toString();
        final Instant expires = Instant.now().plus(Duration.ofHours(8));
    }

    public static void main(String[] args) throws Exception {
        TicketStore store = new TicketStore(Path.of("data"));
        try {
            WebApp app = new WebApp(new ParkingLot(ParkingLot.CAPACITY, store),
                    new AttendantAuth(Path.of("data")));
            int port = Integer.getInteger("parking.port", 8080);
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            server.createContext("/", app::handle);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                server.stop(0);
                try { store.close(); } catch (IOException e) { System.err.println(e.getMessage()); }
            }));
            server.start();
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            System.out.println("Parking Lot System is running at " + url);
            System.out.println("Stop the project in NetBeans to close the server.");
            if (!Boolean.getBoolean("parking.noBrowser") && Desktop.isDesktopSupported()) {
                try { Desktop.getDesktop().browse(URI.create(url)); }
                catch (Exception e) { System.out.println("Open " + url + " in your browser."); }
            }
        } catch (Exception e) {
            store.close();
            throw e;
        }
    }

    private synchronized void handle(HttpExchange exchange) throws IOException {
        try {
            String route = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            sessions.entrySet().removeIf(entry -> entry.getValue().expires.isBefore(Instant.now()));
            String sessionId = sessionId(exchange);
            Session session = sessions.get(sessionId);
            if (route.equals("/api/login") && method.equals("POST")) {
                String origin = exchange.getRequestHeaders().getFirst("Origin");
                if (origin != null && !origin.equals("http://" + exchange.getRequestHeaders().getFirst("Host"))) {
                    send(exchange, 403, "application/json", "{\"error\":\"Open the local parking login page.\"}");
                    return;
                }
                if (Instant.now().isBefore(blockedUntil)) {
                    send(exchange, 429, "application/json", "{\"error\":\"Too many attempts. Try again in 30 seconds.\"}");
                    return;
                }
                Map<String, String> credentials = readForm(exchange);
                if (!auth.verify(credentials.getOrDefault("id", ""), credentials.getOrDefault("password", ""))) {
                    failedLogins++;
                    if (failedLogins >= 5) {
                        blockedUntil = Instant.now().plusSeconds(30);
                        failedLogins = 0;
                    }
                    send(exchange, 401, "application/json", "{\"error\":\"Incorrect attendant ID or password.\"}");
                    return;
                }
                failedLogins = 0;
                sessions.remove(sessionId);
                String newId = UUID.randomUUID().toString();
                sessions.put(newId, new Session());
                exchange.getResponseHeaders().set("Set-Cookie", "parking_session=" + newId + "; Path=/; HttpOnly; SameSite=Strict");
                send(exchange, 200, "application/json", "{\"id\":" + quote(auth.getUserId()) + "}");
                return;
            }
            if (route.startsWith("/api/") && session == null) {
                send(exchange, 401, "application/json", "{\"error\":\"Sign in to continue.\"}");
                return;
            }
            if (route.equals("/api/state") && method.equals("GET")) {
                send(exchange, 200, "application/json", state(session));
            } else if (route.startsWith("/api/") && method.equals("POST")) {
                if (!session.csrf.equals(exchange.getRequestHeaders().getFirst("X-Parking-Token"))) {
                    send(exchange, 403, "application/json", "{\"error\":\"Refresh the dashboard to reconnect.\"}");
                    return;
                }
                Map<String, String> form = readForm(exchange);
                if (route.equals("/api/logout")) {
                    sessions.remove(sessionId);
                    exchange.getResponseHeaders().set("Set-Cookie", "parking_session=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");
                    send(exchange, 200, "application/json", "{}");
                } else if (route.equals("/api/entry")) {
                    String type = form.getOrDefault("type", "");
                    String plate = form.getOrDefault("plate", "");
                    Vehicle vehicle;
                    if (type.equals("Car")) vehicle = new Car(plate);
                    else if (type.equals("Bike")) vehicle = new Bike(plate);
                    else throw new IllegalArgumentException("Choose a car or bike.");
                    ParkingTicket ticket = lot.park(vehicle, Instant.now());
                    send(exchange, 201, "application/json", ticket(ticket, Instant.now()));
                } else if (route.equals("/api/checkout")) {
                    ParkingTicket ticket = lot.find(form.getOrDefault("id", ""));
                    if (ticket == null) throw new IllegalArgumentException("This ticket has already been checked out.");
                    Instant now = Instant.now();
                    String receipt = ticket(ticket, now);
                    lot.checkOut(ticket, now);
                    send(exchange, 200, "application/json", receipt);
                } else {
                    send(exchange, 404, "application/json", "{\"error\":\"Unknown operation.\"}");
                }
            } else if (method.equals("GET")) {
                String resource;
                String contentType;
                switch (route) {
                    case "/": resource = "index.html"; contentType = "text/html"; break;
                    case "/app.css": resource = "app.css"; contentType = "text/css"; break;
                    case "/app.js": resource = "app.js"; contentType = "text/javascript"; break;
                    default: send(exchange, 404, "text/plain", "Page not found"); return;
                }
                try (InputStream in = WebApp.class.getResourceAsStream("/web/" + resource)) {
                    if (in == null) throw new IOException("Missing web resources. Rebuild the project.");
                    send(exchange, 200, contentType, new String(in.readAllBytes(), StandardCharsets.UTF_8));
                }
            } else {
                send(exchange, 405, "text/plain", "Method not allowed");
            }
        } catch (ParkingFullException | IllegalArgumentException e) {
            send(exchange, 409, "application/json", "{\"error\":" + quote(e.getMessage()) + "}");
        } catch (IOException | GeneralSecurityException e) {
            System.err.println(e.getMessage());
            send(exchange, 500, "application/json", "{\"error\":\"Could not save this change. Please try again.\"}");
        } finally {
            exchange.close();
        }
    }

    private String state(Session session) {
        Instant now = Instant.now();
        StringBuilder json = new StringBuilder("{\"token\":" + quote(session.csrf)
                + ",\"attendant\":" + quote(auth.getUserId())
                + ",\"now\":" + quote(now.toString())
                + ",\"today\":" + quote(now.atZone(Payment.REPORT_ZONE).toLocalDate().toString())
                + ",\"timeZone\":" + quote(Payment.REPORT_ZONE.getId()) + ",\"slots\":[");
        for (ParkingSlot slot : lot.getSlots()) {
            if (slot.getNumber() > 1) json.append(',');
            json.append("{\"label\":").append(quote(slot.getLabel())).append(",\"ticket\":");
            json.append(slot.isAvailable() ? "null" : ticket(slot.getTicket(), now)).append('}');
        }
        json.append("],\"payments\":[");
        boolean first = true;
        for (Payment payment : lot.getPayments()) {
            if (!first) json.append(',');
            first = false;
            ParkingTicket ticket = payment.getTicket();
            json.append("{\"id\":").append(quote(ticket.getId()))
                    .append(",\"plate\":").append(quote(ticket.getVehicle().getNumberPlate()))
                    .append(",\"type\":").append(quote(ticket.getVehicle().getType()))
                    .append(",\"entry\":").append(quote(ticket.getEntryTime().toString()))
                    .append(",\"exit\":").append(quote(payment.getExitTime().toString()))
                    .append(",\"amount\":").append(payment.getAmount())
                    .append(",\"date\":").append(quote(payment.getDate().toString())).append('}');
        }
        return json.append("]}").toString();
    }

    private static String ticket(ParkingTicket ticket, Instant now) {
        return "{\"id\":" + quote(ticket.getId())
                + ",\"slot\":" + quote(String.format("S%02d", ticket.getSlotNumber()))
                + ",\"plate\":" + quote(ticket.getVehicle().getNumberPlate())
                + ",\"type\":" + quote(ticket.getVehicle().getType())
                + ",\"entry\":" + quote(ticket.getEntryTime().toString())
                + ",\"exit\":" + quote(now.toString())
                + ",\"fee\":" + ticket.feeAt(now)
                + ",\"rate\":" + ticket.getVehicle().calculateFee()
                + ",\"hours\":" + Vehicle.billableHours(ticket.durationAt(now)) + "}";
    }

    private static Map<String, String> form(String body) {
        Map<String, String> values = new HashMap<>();
        for (String field : body.split("&")) {
            String[] pair = field.split("=", 2);
            if (pair.length == 2) values.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return values;
    }

    private static Map<String, String> readForm(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(4097);
        if (bytes.length > 4096) throw new IllegalArgumentException("Request is too large.");
        return form(new String(bytes, StandardCharsets.UTF_8));
    }

    private static String sessionId(HttpExchange exchange) {
        String cookies = exchange.getRequestHeaders().getFirst("Cookie");
        if (cookies == null) return "";
        for (String cookie : cookies.split(";")) {
            String[] pair = cookie.trim().split("=", 2);
            if (pair.length == 2 && pair[0].equals("parking_session")) return pair[1];
        }
        return "";
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\"";
    }

    private static void send(HttpExchange exchange, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
