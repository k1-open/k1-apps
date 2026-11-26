package utils;

import android.util.Base64;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Password hashing for the local demo account database.
 *
 * Passwords are never stored as plaintext. PBKDF2-SHA256 is used when the
 * platform provider supports it; PBKDF2-HMAC-SHA1 is retained as a fallback
 * for older Android providers. The stored value contains the algorithm,
 * iteration count, random salt and derived key.
 */
public final class PasswordHasher {

    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final String SHA256 = "PBKDF2WithHmacSHA256";
    private static final String SHA1 = "PBKDF2WithHmacSHA1";
    private static final String PREFIX_256 = "pbkdf2-sha256";
    private static final String PREFIX_1 = "pbkdf2-sha1";

    private PasswordHasher() {
    }

    public static boolean isHashed(String value) {
        return value != null
                && (value.startsWith(PREFIX_256 + "$") || value.startsWith(PREFIX_1 + "$"));
    }

    public static String hash(String password) {
        if (password == null) password = "";
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);

        String algorithm = SHA256;
        String prefix = PREFIX_256;
        byte[] derived;
        try {
            derived = derive(algorithm, password, salt, ITERATIONS, KEY_BITS);
        } catch (GeneralSecurityException sha256Unavailable) {
            algorithm = SHA1;
            prefix = PREFIX_1;
            try {
                derived = derive(algorithm, password, salt, ITERATIONS, KEY_BITS);
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("Password hashing is unavailable", e);
            }
        }

        return prefix + "$" + ITERATIONS + "$"
                + Base64.encodeToString(salt, Base64.NO_WRAP) + "$"
                + Base64.encodeToString(derived, Base64.NO_WRAP);
    }

    public static boolean verify(String password, String stored) {
        if (stored == null) return false;
        if (password == null) password = "";

        // Compatibility for local demo databases created before hashing was added.
        // It is upgraded immediately after a successful login.
        if (!isHashed(stored)) {
            return MessageDigest.isEqual(
                    stored.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    password.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        try {
            String[] parts = stored.split("\\$", -1);
            if (parts.length != 4) return false;
            String prefix = parts[0];
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.decode(parts[2], Base64.NO_WRAP);
            byte[] expected = Base64.decode(parts[3], Base64.NO_WRAP);
            String algorithm = PREFIX_256.equals(prefix) ? SHA256
                    : PREFIX_1.equals(prefix) ? SHA1 : null;
            if (algorithm == null || iterations < 10_000) return false;
            byte[] actual = derive(algorithm, password, salt, iterations, expected.length * 8);
            return MessageDigest.isEqual(expected, actual);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(String algorithm, String password, byte[] salt,
                                 int iterations, int keyBits) throws GeneralSecurityException {
        char[] chars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, keyBits);
        try {
            return SecretKeyFactory.getInstance(algorithm).generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
            Arrays.fill(chars, '\0');
        }
    }
}