package parking;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/** A registered vehicle. Each subclass supplies its own parking tariff. */
public abstract class Vehicle {
    private final String numberPlate;

    protected Vehicle(String numberPlate) {
        String plate = Objects.requireNonNull(numberPlate).trim().toUpperCase(Locale.ROOT);
        if (plate.length() < 2 || plate.length() > 16
                || !plate.matches("[A-Z0-9]+(?:[ -][A-Z0-9]+)*")) {
            throw new IllegalArgumentException(
                    "Use 2 to 16 letters, digits, spaces or hyphens, for example ABC-123.");
        }
        this.numberPlate = plate.replace(' ', '-');
    }

    public final String getNumberPlate() {
        return numberPlate;
    }

    static String plateKey(String plate) {
        return plate.trim().toUpperCase(Locale.ROOT).replace(" ", "").replace("-", "");
    }

    public static long billableHours(Duration stay) {
        if (stay.isNegative()) {
            throw new IllegalArgumentException("The exit time is earlier than the entry time. Check the clock.");
        }
        long hours = stay.toHours();
        if (!stay.minusHours(hours).isZero()) {
            hours++;
        }
        return Math.max(1, hours);
    }

    public abstract String getType();

    /** Fee for the first started hour. Each vehicle class sets its own amount. */
    public abstract long calculateFee();

    /** Longer stays use the same vehicle-specific charge for each started hour. */
    public final long calculateFee(Duration stay) {
        return billableHours(stay) * calculateFee();
    }
}
