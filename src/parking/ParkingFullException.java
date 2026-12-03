package parking;

/** A normal business outcome that the attendant menu can recover from. */
public final class ParkingFullException extends Exception {
    private static final long serialVersionUID = 1L;

    public ParkingFullException() {
        super("All slots are occupied. Check out a vehicle to make space.");
    }
}
