package parking;

import java.util.Locale;

public final class ParkingSlot {
    private final int number;
    private ParkingTicket ticket;

    ParkingSlot(int number) {
        this.number = number;
    }

    public int getNumber() {
        return number;
    }

    public String getLabel() {
        return String.format(Locale.ROOT, "S%02d", number);
    }

    public boolean isAvailable() {
        return ticket == null;
    }

    public ParkingTicket getTicket() {
        return ticket;
    }

    void occupy(ParkingTicket newTicket) {
        if (!isAvailable() || newTicket.getSlotNumber() != number) {
            throw new IllegalStateException("Ticket does not match an available slot.");
        }
        ticket = newTicket;
    }

    void release() {
        ticket = null;
    }
}
