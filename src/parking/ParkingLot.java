package parking;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ParkingLot {
    public static final int CAPACITY = 12;
    private final List<ParkingSlot> slots = new ArrayList<>();
    private final TicketStore store;
    private long nextNumber;
    private final List<Payment> payments = new ArrayList<>();

    ParkingLot(int capacity, TicketStore store) throws IOException {
        if (capacity < 1) {
            throw new IllegalArgumentException("Capacity must be at least one.");
        }
        this.store = store;
        for (int i = 1; i <= capacity; i++) {
            slots.add(new ParkingSlot(i));
        }
        TicketStore.Snapshot snapshot = store.load();
        nextNumber = snapshot.nextNumber;
        Set<Long> numbers = new HashSet<>();
        Set<String> plates = new HashSet<>();
        for (ParkingTicket ticket : snapshot.tickets) {
            int slot = ticket.getSlotNumber();
            if (slot < 1 || slot > capacity || !slots.get(slot - 1).isAvailable()
                    || !numbers.add(ticket.getNumber())
                    || !plates.add(Vehicle.plateKey(ticket.getVehicle().getNumberPlate()))) {
                throw new IOException("Conflicting slot, plate or ticket in active-tickets.txt at " + ticket.getId());
            }
            slots.get(slot - 1).occupy(ticket);
        }
        for (Payment payment : snapshot.payments) {
            if (!numbers.add(payment.getTicket().getNumber())) {
                throw new IOException("A paid ticket appears more than once or is still active.");
            }
            payments.add(payment);
        }
    }

    public List<ParkingSlot> getSlots() {
        return Collections.unmodifiableList(slots);
    }

    public int getFreeCount() {
        int count = 0;
        for (ParkingSlot slot : slots) {
            if (slot.isAvailable()) {
                count++;
            }
        }
        return count;
    }

    public List<Payment> getPayments() {
        return Collections.unmodifiableList(payments);
    }

    public ParkingTicket find(String query) {
        String key = Vehicle.plateKey(query);
        for (ParkingSlot slot : slots) {
            ParkingTicket ticket = slot.getTicket();
            if (ticket != null && (ticket.getId().equals(query.trim())
                    || Vehicle.plateKey(ticket.getVehicle().getNumberPlate()).equals(key))) {
                return ticket;
            }
        }
        return null;
    }

    public ParkingTicket park(Vehicle vehicle, Instant entryTime) throws IOException, ParkingFullException {
        if (find(vehicle.getNumberPlate()) != null) {
            throw new IllegalArgumentException("That plate is already parked. Use Find ticket to locate it.");
        }
        for (ParkingSlot slot : slots) {
            if (slot.isAvailable()) {
                if (nextNumber == Long.MAX_VALUE) {
                    throw new IllegalStateException("The ticket sequence is exhausted.");
                }
                ParkingTicket ticket = new ParkingTicket(nextNumber, slot.getNumber(), vehicle, entryTime);
                List<ParkingTicket> tickets = activeTickets();
                tickets.add(ticket);
                store.save(nextNumber + 1, tickets, payments);
                slot.occupy(ticket);
                nextNumber++;
                return ticket;
            }
        }
        throw new ParkingFullException();
    }

    public long checkOut(ParkingTicket ticket, Instant exitTime) throws IOException {
        ParkingSlot slot = slots.get(ticket.getSlotNumber() - 1);
        if (slot.getTicket() != ticket) {
            throw new IllegalArgumentException("That ticket is no longer active.");
        }
        long fee = ticket.feeAt(exitTime);
        List<ParkingTicket> tickets = activeTickets();
        tickets.remove(ticket);
        Payment payment = new Payment(ticket, exitTime, fee);
        List<Payment> updatedPayments = new ArrayList<>(payments);
        updatedPayments.add(payment);
        store.save(nextNumber, tickets, updatedPayments);
        payments.add(payment);
        slot.release();
        return fee;
    }

    private List<ParkingTicket> activeTickets() {
        List<ParkingTicket> tickets = new ArrayList<>();
        for (ParkingSlot slot : slots) {
            if (!slot.isAvailable()) {
                tickets.add(slot.getTicket());
            }
        }
        return tickets;
    }
}
