package parking;

public final class Bike extends Vehicle {
    public static final int HOURLY_RATE = 50;

    public Bike(String plate) {
        super(plate);
    }

    @Override
    public String getType() {
        return "Bike";
    }

    @Override
    public long calculateFee() {
        return HOURLY_RATE;
    }
}
