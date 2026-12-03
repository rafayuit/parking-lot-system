package parking;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.stream.Stream;

/** Run with NetBeans Test Project or with "ant test". Uses a disposable data folder. */
public final class ParkingLotChecks {
    private static final Instant START = Instant.parse("2026-01-01T09:00:00Z");
    private static int passed;

    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("parking-checks-");
        try {
            fees();
            registrationAndExit(root.resolve("desk"));
            storageFailures(root.resolve("storage"));
            damagedData(root.resolve("damaged"));
            menu(root.resolve("menu"));
            payments(root.resolve("payments"));
            System.out.println(passed + " checks passed.");
        } finally {
            try (Stream<Path> files = Files.walk(root)) {
                for (Path path : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void fees() throws Exception {
        Vehicle car = new Car("abc-123");
        Vehicle bike = new Bike("xyz 99");
        check(car.calculateFee(Duration.ZERO) == 100, "Minimum car charge");
        check(bike.calculateFee(Duration.ofHours(1)) == 50, "Exact-hour bike charge");
        check(car.calculateFee(Duration.ofHours(1)) == 100, "Exact-hour car charge");
        Duration justOver = Duration.ofHours(1).plusNanos(1);
        check(car.calculateFee(justOver) == 200 && bike.calculateFee(justOver) == 100,
                "Polymorphic rates just past an hour boundary");
        check(bike.calculateFee(Duration.ofHours(25)) == 1250, "Multi-day stay");
        expect(IllegalArgumentException.class, () -> car.calculateFee(Duration.ofSeconds(-1)),
                "Clock reversal is rejected");
        expect(IllegalArgumentException.class, () -> new Car("#123"), "Invalid plate is rejected");
    }

    private static void registrationAndExit(Path dir) throws Exception {
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            check(lot.getFreeCount() == 2, "New lot starts empty");
            ParkingTicket first = lot.park(new Car("abc-123"), START);
            check(first.getId().equals("#000001") && first.getSlotNumber() == 1, "First slot and ticket assigned");
            check(lot.find("abc 123") == first && lot.find("#000001") == first, "Lookup by plate or ticket");
            expect(IllegalArgumentException.class, () -> lot.park(new Bike("ABC123"), START),
                    "A plate cannot occupy two slots");
            lot.park(new Bike("BK-76"), START);
            expect(ParkingFullException.class, () -> lot.park(new Car("K-9"), START),
                    "A full lot raises ParkingFullException");
            expect(IOException.class, () -> {
                try (TicketStore second = new TicketStore(dir)) {
                    new ParkingLot(2, second);
                }
            }, "Second writer is blocked");
        }
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            ParkingTicket first = lot.find("abc123");
            check(lot.getFreeCount() == 0 && first.getEntryTime().equals(START)
                    && lot.find("BK76").getVehicle() instanceof Bike, "Restart restores slots, times and vehicle types");
            check(lot.checkOut(first, START.plusSeconds(3601)) == 200, "Checkout applies car rate");
            check(lot.find(first.getId()) == null && lot.getFreeCount() == 1, "Checkout releases the slot");
            ParkingTicket third = lot.park(new Bike("ABC 123"), START);
            check(third.getSlotNumber() == 1 && third.getNumber() == 3, "Released slot reused with fresh ticket");
            expect(IllegalArgumentException.class, () -> lot.checkOut(first, START), "Old ticket cannot release a new vehicle");
            lot.checkOut(third, START);
            lot.checkOut(lot.find("BK76"), START);
        }
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            check(lot.getFreeCount() == 2 && lot.park(new Car("R-1"), START).getNumber() == 4,
                    "Ticket sequence survives an empty-lot restart");
        }
    }

    private static void storageFailures(Path dir) throws Exception {
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            ParkingTicket first = lot.park(new Car("A-1"), START);
            Path file = dir.resolve("active-tickets.txt");
            Path previous = dir.resolve("previous.txt");
            Files.move(file, previous);
            Files.createDirectory(file);
            Files.writeString(file.resolve("block"), "keep");
            expect(IOException.class, () -> lot.park(new Bike("B-2"), START), "Failed save rejects entry");
            expect(IOException.class, () -> lot.checkOut(first, START), "Failed save rejects checkout");
            check(lot.getFreeCount() == 1 && lot.find("A1") == first && lot.find("B2") == null,
                    "Failed transactions leave in-memory slots consistent");
            check(lot.getPayments().isEmpty(), "Failed checkout cannot create revenue");
            Files.delete(file.resolve("block"));
            Files.delete(file);
            Files.move(previous, file);
            check(lot.park(new Bike("B-2"), START).getNumber() == 2, "Retry succeeds without consuming a ticket number");
        }
    }

    private static void damagedData(Path dir) throws Exception {
        Files.createDirectories(dir);
        Path file = dir.resolve("active-tickets.txt");
        String record = "1\t1\tCar\tABC-123\t" + START + "\n";
        String[] invalid = {"truncated", "PARKING-LOT\t1\nNEXT\tx\n",
                "PARKING-LOT\t1\nNEXT\t3\n" + record + "2\t1\tBike\tB2\t" + START,
                "PARKING-LOT\t1\nNEXT\t3\n" + record + "2\t2\tCar\tABC123\t" + START};
        for (String contents : invalid) {
            Files.writeString(file, contents);
            try (TicketStore store = new TicketStore(dir)) {
                expect(IOException.class, () -> new ParkingLot(2, store), "Damaged or conflicting snapshot rejected");
            }
            check(contents.equals(Files.readString(file)), "Original snapshot preserved");
        }
    }

    private static void menu(Path dir) throws Exception {
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(1, store);
            String script = String.join("\n", "?", "1", "1", "ABC-123", "1", "2", "NEW-9", "2",
                    "3", "missing", "3", "ABC123", "4", "#000001", "n", "0", "");
            String output = session(lot, script);
            check(output.contains("Choose 0") && output.contains("ENTRY TICKET  /  #000001"), "Menu recovers from invalid choice");
            check(output.contains("All slots are occupied") && output.contains("Occupied")
                    && output.contains("SLOT BOARD"), "Full lot handled and slot board reachable");
            check(output.contains("No active ticket matches") && output.contains("ACTIVE TICKET  /  #000001"),
                    "Menu finds active tickets and handles unknown queries");
            check(output.contains("Checkout cancelled") && lot.getFreeCount() == 0, "Cancelled checkout keeps ticket active");
            session(lot, "4\nABC123\n");
            check(lot.getFreeCount() == 0, "End of input cancels an unconfirmed checkout");
            output = session(lot, "4\nABC123\nmaybe\ny\n0\n");
            check(output.contains("PAYMENT RECEIPT  /  #000001") && output.contains("PKR 100")
                    && output.contains("slot S01 released") && lot.getFreeCount() == 1,
                    "Confirmed payment produces receipt and releases slot");
        }
    }

    private static String session(ParkingLot lot, String commands) throws IOException {
        StringWriter result = new StringWriter();
        ParkingApp app = new ParkingApp(lot, new BufferedReader(new StringReader(commands)),
                new PrintWriter(result, true), Clock.fixed(START, ZoneOffset.UTC));
        app.run();
        return result.toString();
    }

    private static void payments(Path dir) throws Exception {
        Instant beforeMidnight = Instant.parse("2026-01-01T18:59:59Z");
        Instant afterMidnight = Instant.parse("2026-01-01T19:00:01Z");
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            ParkingTicket car = lot.park(new Car("REV-1"), beforeMidnight.minusSeconds(3600));
            lot.checkOut(car, beforeMidnight);
            check(lot.getPayments().size() == 1 && lot.getPayments().get(0).getAmount() == 100,
                    "Checkout records the amount paid");
            check(lot.getPayments().get(0).getDate().toString().equals("2026-01-01"),
                    "Payment date before Pakistan midnight");
            expect(IllegalArgumentException.class, () -> lot.checkOut(car, afterMidnight),
                    "Repeated checkout cannot credit payment twice");
            ParkingTicket bike = lot.park(new Bike("REV-2"), beforeMidnight.minusSeconds(7200));
            lot.checkOut(bike, afterMidnight);
            check(lot.getPayments().get(1).getDate().toString().equals("2026-01-02")
                    && lot.getPayments().get(1).getAmount() == 150,
                    "Started-hour fee credited on Pakistan checkout date");
            lot.park(new Car("STILL-1"), afterMidnight);
        }
        try (TicketStore store = new TicketStore(dir)) {
            ParkingLot lot = new ParkingLot(2, store);
            check(lot.getPayments().stream().mapToLong(Payment::getAmount).sum() == 250
                    && lot.find("STILL1") != null, "Restart preserves payment history with active tickets");
        }
        Path legacyDir = dir.resolve("legacy");
        Files.createDirectories(legacyDir);
        Files.writeString(legacyDir.resolve("active-tickets.txt"),
                "PARKING-LOT\t1\nNEXT\t2\n1\t1\tCar\tOLD-1\t" + START + "\n");
        try (TicketStore store = new TicketStore(legacyDir)) {
            ParkingLot lot = new ParkingLot(2, store);
            check(lot.find("OLD1") != null && lot.getPayments().isEmpty(), "Legacy tickets load with an empty payment history");
            lot.checkOut(lot.find("OLD1"), START);
        }
        try (TicketStore store = new TicketStore(legacyDir)) {
            ParkingLot lot = new ParkingLot(2, store);
            check(lot.getPayments().size() == 1 && lot.getFreeCount() == 2,
                    "Legacy file upgrades after a completed checkout");
        }
    }

    private static void check(boolean condition, String name) {
        if (!condition) {
            throw new AssertionError(name);
        }
        passed++;
        System.out.println("PASS  " + name);
    }

    @FunctionalInterface
    private interface Operation {
        void run() throws Exception;
    }

    private static void expect(Class<? extends Exception> type, Operation operation, String name) throws Exception {
        try {
            operation.run();
        } catch (Exception e) {
            if (!type.isInstance(e)) {
                throw e;
            }
            check(true, name);
            return;
        }
        throw new AssertionError(name);
    }
}
