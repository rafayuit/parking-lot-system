package parking;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Stores the local attendant account with a salted password hash. */
final class AttendantAuth {
    private static final int ITERATIONS = 600_000;
    private final String userId;
    private final byte[] salt;
    private final byte[] passwordHash;

    AttendantAuth(Path directory) throws IOException, GeneralSecurityException {
        Path file = directory.resolve("attendant.properties");
        Properties properties = new Properties();
        if (!Files.exists(file)) {
            byte[] newSalt = new byte[24];
            new SecureRandom().nextBytes(newSalt);
            properties.setProperty("id", "attendant");
            properties.setProperty("salt", Base64.getEncoder().encodeToString(newSalt));
            properties.setProperty("passwordHash", Base64.getEncoder().encodeToString(hash("Park@12345", newSalt)));
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)) {
                properties.store(writer, "Parking attendant account - PBKDF2-HMAC-SHA256");
            }
        } else {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        }
        try {
            userId = properties.getProperty("id");
            salt = Base64.getDecoder().decode(properties.getProperty("salt", ""));
            passwordHash = Base64.getDecoder().decode(properties.getProperty("passwordHash", ""));
            if (userId == null || userId.isBlank() || salt.length != 24 || passwordHash.length != 32) {
                throw new IllegalArgumentException("Incomplete account");
            }
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid attendant.properties account file.", e);
        }
    }

    boolean verify(String id, String password) throws GeneralSecurityException {
        boolean passwordMatches = MessageDigest.isEqual(passwordHash, hash(password, salt));
        return userId.equals(id) && passwordMatches;
    }

    String getUserId() {
        return userId;
    }

    private static byte[] hash(String password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
