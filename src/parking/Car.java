package parking;

public final class Car extends Vehicle {
    public static final int HOURLY_RATE = 100;

    public Car(String plate) {
        super(plate);
    }

    @Override
    public String getType() {
        return "Car";
    }

    @Override
    public long calculateFee() {
        return HOURLY_RATE;
    }
}
