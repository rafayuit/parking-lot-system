package parking;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Owns the text file and keeps two attendants from updating the same copy. */
final class TicketStore implements AutoCloseable {
    private static final String HEADER = "PARKING-LOT\t2";
    private final Path file;
    private final FileChannel lockChannel;

    TicketStore(Path directory) throws IOException {
        Files.createDirectories(directory);
        file = directory.resolve("active-tickets.txt");
        lockChannel = FileChannel.open(directory.resolve("parking.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = lockChannel.tryLock();
            if (lock == null) {
                throw inUse();
            }
        } catch (OverlappingFileLockException e) {
            lockChannel.close();
            throw inUse();
        } catch (IOException e) {
            lockChannel.close();
            throw e;
        }
    }

    private IOException inUse() {
        return new IOException("Another parking console is using " + file.toAbsolutePath());
    }

    static final class Snapshot {
        final long nextNumber;
        final List<ParkingTicket> tickets;
        final List<Payment> payments;

        Snapshot(long nextNumber, List<ParkingTicket> tickets, List<Payment> payments) {
            this.nextNumber = nextNumber;
            this.tickets = tickets;
            this.payments = payments;
        }
    }

    Snapshot load() throws IOException {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (NoSuchFileException e) {
            return new Snapshot(1, List.of(), List.of());
        }
        if (lines.size() < 2 || !(HEADER.equals(lines.get(0)) || "PARKING-LOT\t1".equals(lines.get(0)))) {
            throw new IOException("Invalid parking file header in " + file);
        }
        List<ParkingTicket> tickets = new ArrayList<>();
        List<Payment> payments = new ArrayList<>();
        boolean legacy = lines.get(0).endsWith("\t1");
        int row = 2;
        try {
            String[] counter = lines.get(1).split("\t", -1);
            if (counter.length != 2 || !"NEXT".equals(counter[0])) {
                throw new IllegalArgumentException("Missing ticket counter");
            }
            long next = Long.parseLong(counter[1]);
            if (next < 1) {
                throw new IllegalArgumentException("Invalid ticket counter");
            }
            for (row = 3; row <= lines.size(); row++) {
                String[] fields = lines.get(row - 1).split("\t", -1);
                int offset = legacy ? 0 : 1;
                boolean paid = !legacy && fields[0].equals("PAID");
                if (fields.length != (paid ? 8 : 5) + offset
                        || (!legacy && !paid && !fields[0].equals("ACTIVE"))) {
                    throw new IllegalArgumentException("Invalid ticket or payment fields");
                }
                long number = Long.parseLong(fields[offset]);
                if (number < 1 || number >= next) {
                    throw new IllegalArgumentException("Ticket number is outside the issued range");
                }
                Vehicle vehicle;
                switch (fields[offset + 2]) {
                    case "Car":  vehicle = new Car(fields[offset + 3]); break;
                    case "Bike": vehicle = new Bike(fields[offset + 3]); break;
                    default: throw new IllegalArgumentException("Unknown vehicle type");
                }
                ParkingTicket ticket = new ParkingTicket(number, Integer.parseInt(fields[offset + 1]),
                        vehicle, Instant.parse(fields[offset + 4]));
                if (paid) {
                    Payment payment = new Payment(ticket, Instant.parse(fields[offset + 5]),
                            Long.parseLong(fields[offset + 6]));
                    if (!payment.getDate().toString().equals(fields[offset + 7])) {
                        throw new IllegalArgumentException("Payment date does not match exit time");
                    }
                    payments.add(payment);
                } else {
                    tickets.add(ticket);
                }
            }
            return new Snapshot(next, tickets, payments);
        } catch (IllegalArgumentException | DateTimeException e) {
            throw new IOException("Invalid data at line " + row + " in " + file + " (" + e.getMessage() + ")", e);
        }
    }

    void save(long nextNumber, List<ParkingTicket> tickets, List<Payment> payments) throws IOException {
        // Publish the complete next state in one rename. A failed write leaves the old file usable.
        Path temporary = Files.createTempFile(file.getParent(), "parking-", ".tmp");
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                writer.write(HEADER);
                writer.newLine();
                writer.write("NEXT\t" + nextNumber);
                writer.newLine();
                for (ParkingTicket ticket : tickets) {
                    writer.write("ACTIVE\t" + ticketLine(ticket));
                    writer.newLine();
                }
                for (Payment payment : payments) {
                    writer.write("PAID\t" + ticketLine(payment.getTicket()) + "\t"
                            + payment.getExitTime() + "\t" + payment.getAmount() + "\t" + payment.getDate());
                    writer.newLine();
                }
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String ticketLine(ParkingTicket ticket) {
        Vehicle vehicle = ticket.getVehicle();
        return ticket.getNumber() + "\t" + ticket.getSlotNumber()
                + "\t" + vehicle.getType() + "\t" + vehicle.getNumberPlate()
                + "\t" + ticket.getEntryTime();
    }

    @Override
    public void close() throws IOException {
        lockChannel.close();
    }
}
