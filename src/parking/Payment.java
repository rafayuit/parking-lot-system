package parking;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/** An immutable receipt recorded when a checkout is saved. */
public final class Payment {
    public static final ZoneId REPORT_ZONE = ZoneId.of("Asia/Karachi");
    private final ParkingTicket ticket;
    private final Instant exitTime;
    private final long amount;

    Payment(ParkingTicket ticket, Instant exitTime, long amount) {
        this.ticket = Objects.requireNonNull(ticket);
        this.exitTime = Objects.requireNonNull(exitTime);
        if (ticket.getSlotNumber() < 1 || exitTime.isBefore(ticket.getEntryTime()) || amount <= 0) {
            throw new IllegalArgumentException("Invalid payment amount or exit time.");
        }
        this.amount = amount;
    }

    public ParkingTicket getTicket() { return ticket; }
    public Instant getExitTime() { return exitTime; }
    public long getAmount() { return amount; }
    public LocalDate getDate() { return exitTime.atZone(REPORT_ZONE).toLocalDate(); }
}
