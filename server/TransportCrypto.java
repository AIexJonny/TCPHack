/*
 * Decompiled with CFR 0.152.
 */
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class TransportCrypto {
    public static final String PREFIX = "E1:";
    private static final String SALT = "tcp-client-transport-v1";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int NONCE_LENGTH = 12;
    private static final int TAG_BITS = 128;
    public static final long FRESHNESS_MS = 300000L;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TransportCrypto() {
    }

    public static SecretKeySpec deriveKey(String string) {
        if (string == null || string.isEmpty()) {
            return null;
        }
        try {
            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
            messageDigest.update(SALT.getBytes(StandardCharsets.UTF_8));
            byte[] byArray = messageDigest.digest(string.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(byArray, "AES");
        }
        catch (Exception exception) {
            return null;
        }
    }

    public static String encrypt(SecretKeySpec secretKeySpec, String string) {
        if (secretKeySpec == null || string == null) {
            return null;
        }
        try {
            byte[] byArray = new byte[12];
            RANDOM.nextBytes(byArray);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(1, (Key)secretKeySpec, new GCMParameterSpec(128, byArray));
            byte[] byArray2 = cipher.doFinal(string.getBytes(StandardCharsets.UTF_8));
            byte[] byArray3 = new byte[byArray.length + byArray2.length];
            System.arraycopy(byArray, 0, byArray3, 0, byArray.length);
            System.arraycopy(byArray2, 0, byArray3, byArray.length, byArray2.length);
            return PREFIX + Base64.getEncoder().encodeToString(byArray3);
        }
        catch (Exception exception) {
            return null;
        }
    }

    public static String decrypt(SecretKeySpec secretKeySpec, String string) {
        if (secretKeySpec == null || string == null || !string.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] byArray = Base64.getDecoder().decode(string.substring(PREFIX.length()));
            if (byArray.length <= 12) {
                return null;
            }
            byte[] byArray2 = new byte[12];
            System.arraycopy(byArray, 0, byArray2, 0, 12);
            byte[] byArray3 = new byte[byArray.length - 12];
            System.arraycopy(byArray, 12, byArray3, 0, byArray3.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(2, (Key)secretKeySpec, new GCMParameterSpec(128, byArray2));
            byte[] byArray4 = cipher.doFinal(byArray3);
            return new String(byArray4, StandardCharsets.UTF_8);
        }
        catch (Exception exception) {
            return null;
        }
    }

    public static boolean isEncrypted(String string) {
        return string != null && string.startsWith(PREFIX);
    }

    public static String wrapRequest(String string) {
        return "ts=" + System.currentTimeMillis() + "|req=" + string;
    }

    public static String wrapResponse(String string) {
        return "ts=" + System.currentTimeMillis() + "|resp=" + string;
    }

    public static String unwrapRequest(String string) {
        String string2 = TransportCrypto.checkFreshness(string, "req=");
        return string2;
    }

    public static String unwrapResponse(String string) {
        return TransportCrypto.checkFreshness(string, "resp=");
    }

    private static String checkFreshness(String string, String string2) {
        if (string == null) {
            return null;
        }
        int n = string.indexOf("|" + string2);
        if (!string.startsWith("ts=") || n < 0) {
            return null;
        }
        try {
            long l = Long.parseLong(string.substring(3, n).trim());
            if (Math.abs(System.currentTimeMillis() - l) > 300000L) {
                return null;
            }
        }
        catch (NumberFormatException numberFormatException) {
            return null;
        }
        return string.substring(n + 1 + string2.length());
    }
}
