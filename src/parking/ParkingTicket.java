package parking;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;

public final class ParkingTicket {
    private final long number;
    private final int slotNumber;
    private final Vehicle vehicle;
    private final Instant entryTime;

    ParkingTicket(long number, int slotNumber, Vehicle vehicle, Instant entryTime) {
        this.number = number;
        this.slotNumber = slotNumber;
        this.vehicle = Objects.requireNonNull(vehicle);
        this.entryTime = Objects.requireNonNull(entryTime);
    }

    public long getNumber() {
        return number;
    }

    public String getId() {
        return String.format(Locale.ROOT, "#%06d", number);
    }

    public int getSlotNumber() {
        return slotNumber;
    }

    public Vehicle getVehicle() {
        return vehicle;
    }

    public Instant getEntryTime() {
        return entryTime;
    }

    public Duration durationAt(Instant exitTime) {
        return Duration.between(entryTime, exitTime);
    }

    public long feeAt(Instant exitTime) {
        return vehicle.calculateFee(durationAt(exitTime));
    }
}
