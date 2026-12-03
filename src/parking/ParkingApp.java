package parking;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Attendant-facing console. All changes to tickets go through ParkingLot. */
public final class ParkingApp {
    private static final String RULE = "-".repeat(70);
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("dd MMM uuuu, HH:mm:ss", Locale.ENGLISH);

    private final ParkingLot lot;
    private final BufferedReader input;
    private final PrintWriter out;
    private final Clock clock;

    ParkingApp(ParkingLot lot, BufferedReader input, PrintWriter out, Clock clock) {
        this.lot = lot;
        this.input = input;
        this.out = out;
        this.clock = clock;
    }

    public static void main(String[] args) {
        Path directory = Path.of("data");
        try (TicketStore store = new TicketStore(directory)) {
            ParkingLot lot = new ParkingLot(ParkingLot.CAPACITY, store);
            ParkingApp app = new ParkingApp(lot, new BufferedReader(new InputStreamReader(System.in)),
                    new PrintWriter(System.out, true), Clock.systemDefaultZone());
            app.run();
        } catch (IOException e) {
            System.err.println("Parking console could not continue: " + e.getMessage());
            System.err.println("Parking data folder: " + directory.toAbsolutePath().normalize());
            System.exit(1);
        }
    }

    void run() throws IOException {
        out.println();
        out.println("PARKING LOT SYSTEM  /  ATTENDANT CONSOLE");
        out.println("Local time zone: " + clock.getZone());
        try {
            while (true) {
                home();
                String choice = prompt("Select an option");
                try {
                    switch (choice) {
                        case "1": vehicleEntry(); break;
                        case "2": slotBoard(); break;
                        case "3": findTicket(); break;
                        case "4": checkout(); break;
                        case "0": out.println("Console closed."); return;
                        default: out.println("Choose 0, 1, 2, 3 or 4.");
                    }
                } catch (ParkingFullException | IllegalArgumentException e) {
                    out.println("Attention: " + e.getMessage());
                }
            }
        } catch (EOFException e) {
            out.println();
            out.println("Input closed. Completed transactions are saved.");
        }
    }

    private void home() {
        int capacity = lot.getSlots().size();
        int available = lot.getFreeCount();
        heading("ATTENDANT DESK");
        out.printf("  %d free   /   %d occupied   /   %d total%n", available, capacity - available, capacity);
        out.println();
        out.println("  [1] Vehicle entry                    [2] View slot board");
        out.println("  [3] Find ticket                      [4] Vehicle checkout");
        out.println("  [0] Close console");
        out.println();
        out.printf("  Per started hour: car PKR %d  |  bike PKR %d  |  minimum 1 hour%n",
                Car.HOURLY_RATE, Bike.HOURLY_RATE);
        out.println(RULE);
    }

    private void vehicleEntry() throws IOException, ParkingFullException {
        heading("VEHICLE ENTRY");
        String type;
        while (true) {
            type = prompt("Vehicle type  [1] Car  [2] Bike  [Enter] Back");
            if (type.isEmpty()) {
                return;
            }
            if (type.equals("1") || type.equals("2")) {
                break;
            }
            out.println("Choose 1 for a car or 2 for a bike.");
        }
        String plate = prompt("Number plate (example ABC-123, Enter to go back)");
        if (plate.isEmpty()) {
            return;
        }
        Vehicle vehicle = type.equals("1") ? new Car(plate) : new Bike(plate);
        ParkingTicket ticket;
        try {
            ticket = lot.park(vehicle, clock.instant());
        } catch (IOException e) {
            out.println("Entry could not be saved. No ticket was issued.");
            out.println("Storage detail: " + e.getMessage());
            return;
        }
        heading("ENTRY TICKET  /  " + ticket.getId());
        printTicket(ticket);
        field("Hourly rate", money(vehicle.calculateFee()));
        out.println("  Give the driver the ticket number and assigned slot.");
    }

    private void slotBoard() {
        heading("SLOT BOARD");
        String format = "  %-5s  %-9s  %-6s  %-16s  %s%n";
        out.printf(format, "SLOT", "STATUS", "TYPE", "NUMBER PLATE", "TICKET");
        out.println(RULE);
        for (ParkingSlot slot : lot.getSlots()) {
            if (slot.isAvailable()) {
                out.printf(format, slot.getLabel(), "Free", "-", "-", "-");
            } else {
                ParkingTicket ticket = slot.getTicket();
                Vehicle vehicle = ticket.getVehicle();
                out.printf(format, slot.getLabel(), "Occupied", vehicle.getType(),
                        vehicle.getNumberPlate(), ticket.getId());
            }
        }
        out.println(RULE);
        out.printf("  %d of %d slots available%n", lot.getFreeCount(), lot.getSlots().size());
    }

    private ParkingTicket requestTicket() throws IOException {
        String query = prompt("Ticket number with # or number plate (Enter to go back)");
        if (query.isEmpty()) {
            return null;
        }
        ParkingTicket ticket = lot.find(query);
        if (ticket == null) {
            out.println("No active ticket matches " + query + ".");
        }
        return ticket;
    }

    private void findTicket() throws IOException {
        heading("FIND TICKET");
        ParkingTicket ticket = requestTicket();
        if (ticket != null) {
            heading("ACTIVE TICKET  /  " + ticket.getId());
            printTicket(ticket);
            Instant now = clock.instant();
            long fee = ticket.feeAt(now);
            field("Time parked", elapsed(ticket.durationAt(now)));
            field("Fee so far", money(fee));
        }
    }

    private void checkout() throws IOException {
        heading("VEHICLE CHECKOUT");
        ParkingTicket ticket = requestTicket();
        if (ticket == null) {
            return;
        }
        Instant exitTime = clock.instant();
        Duration stay = ticket.durationAt(exitTime);
        long fee = ticket.feeAt(exitTime);
        heading("CHECKOUT QUOTE  /  " + ticket.getId());
        printBill(ticket, exitTime, stay, fee);
        while (true) {
            String answer = prompt("Confirm payment and release slot? [y/N]");
            if (answer.isEmpty() || answer.equalsIgnoreCase("n") || answer.equalsIgnoreCase("no")) {
                out.println("Checkout cancelled. The ticket is still active.");
                return;
            }
            if (answer.equalsIgnoreCase("y") || answer.equalsIgnoreCase("yes")) {
                break;
            }
            out.println("Type Y to confirm or press Enter to cancel.");
        }
        try {
            lot.checkOut(ticket, exitTime);
        } catch (IOException e) {
            out.println("Checkout could not be saved. The ticket is still active.");
            out.println("Storage detail: " + e.getMessage());
            return;
        }
        heading("PAYMENT RECEIPT  /  " + ticket.getId());
        printBill(ticket, exitTime, stay, fee);
        field("Status", "Paid  /  slot " + slotLabel(ticket) + " released");
    }

    private void printTicket(ParkingTicket ticket) {
        Vehicle vehicle = ticket.getVehicle();
        field("Number plate", vehicle.getNumberPlate() + "  /  " + vehicle.getType());
        field("Assigned slot", slotLabel(ticket));
        field("Entry time", timestamp(ticket.getEntryTime()));
    }

    private void printBill(ParkingTicket ticket, Instant exitTime, Duration stay, long fee) {
        printTicket(ticket);
        field("Exit time", timestamp(exitTime));
        field("Time parked", elapsed(stay));
        long hours = Vehicle.billableHours(stay);
        field("Charge", hours + (hours == 1 ? " hour x " : " hours x ")
                + money(ticket.getVehicle().calculateFee()));
        field("Total", money(fee));
    }

    private String slotLabel(ParkingTicket ticket) {
        return lot.getSlots().get(ticket.getSlotNumber() - 1).getLabel();
    }

    private String timestamp(Instant time) {
        return STAMP.withZone(clock.getZone()).format(time);
    }

    private static String elapsed(Duration duration) {
        return String.format(Locale.ROOT, "%dh %02dm %02ds", duration.toHours(),
                duration.toMinutesPart(), duration.toSecondsPart());
    }

    private static String money(long amount) {
        return String.format(Locale.US, "PKR %,d", amount);
    }

    private void heading(String title) {
        out.println();
        out.println(RULE);
        out.println("  " + title);
        out.println(RULE);
    }

    private void field(String name, String value) {
        out.printf("  %-15s %s%n", name, value);
    }

    private String prompt(String message) throws IOException {
        out.print(message + " > ");
        out.flush();
        String line = input.readLine();
        if (line == null) {
            throw new EOFException();
        }
        return line.trim();
    }
}
