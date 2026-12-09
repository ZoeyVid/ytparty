package de.zoeyvid.ytparty.relay;

import javax.crypto.Cipher;
import javax.crypto.KEM;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

final class RelayCrypto {
    static final SecureRandom RNG = new SecureRandom();
    static final int MAX_FRAME = 1 << 20;
    static final int MAX_DATA = MAX_FRAME - 16 - 1;
    static final int EC_PUB = 133;
    static final int MLDSA_PUB = 2592;
    private static final byte[] EC_SPKI_HEADER = spkiHeader("EC", EC_PUB);
    private static final byte[] MLDSA_SPKI_HEADER = spkiHeader("ML-DSA-87", MLDSA_PUB);

    private RelayCrypto() {}

    static byte[] parseKey(String s) {
        try {
            byte[] k = Base64.getUrlDecoder().decode(s.replaceAll("\\s", ""));
            return k.length == 48 ? k : null;
        } catch (IllegalArgumentException e) { return null; }
    }

    static byte[] nonce(int dir, long ctr) {
        byte[] n = new byte[12];
        n[0] = (byte) dir;
        for (int i = 0; i < 8; i++) n[11 - i] = (byte) (ctr >>> (8 * i));
        return n;
    }

    static byte[] encrypt(byte[] sk, byte[] nonce, byte[] pt) throws GeneralSecurityException { return gcm(Cipher.ENCRYPT_MODE, sk, nonce, pt); }
    static byte[] decrypt(byte[] sk, byte[] nonce, byte[] ct) throws GeneralSecurityException { return gcm(Cipher.DECRYPT_MODE, sk, nonce, ct); }

    static KeyPair gen(String alg) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance(alg);
        if (alg.equals("EC")) g.initialize(new ECGenParameterSpec("secp521r1"));
        return g.generateKeyPair();
    }

    static byte[] raw(KeyPair kp, int n) { return tail(kp.getPublic().getEncoded(), n); }

    static byte[] ecAgree(PrivateKey priv, byte[] peer) throws GeneralSecurityException {
        KeyAgreement ka = KeyAgreement.getInstance("ECDH");
        ka.init(priv);
        ka.doPhase(publicKey("EC", EC_SPKI_HEADER, peer), true);
        return ka.generateSecret();
    }

    static boolean verify(byte[] pub, byte[] sig, byte[]... parts) throws GeneralSecurityException {
        Signature v = Signature.getInstance("ML-DSA");
        v.initVerify(publicKey("ML-DSA", MLDSA_SPKI_HEADER, pub));
        for (byte[] p : parts) v.update(p);
        return v.verify(sig);
    }

    static byte[] mlkemDecapsulate(PrivateKey priv, byte[] ct) throws GeneralSecurityException {
        return KEM.getInstance("ML-KEM").newDecapsulator(priv).decapsulate(ct).getEncoded();
    }

    static byte[] pad(byte[] b) {
        byte[] p = Arrays.copyOf(b, Math.min(Math.max(256, Integer.highestOneBit(b.length) << 1), MAX_DATA + 1));
        p[b.length] = (byte) 0x80;
        return p;
    }

    static byte[] unpad(byte[] b) throws GeneralSecurityException {
        int i = b.length - 1;
        while (i >= 0 && b[i] == 0) i--;
        if (i < 0 || b[i] != (byte) 0x80) throw new GeneralSecurityException("bad padding");
        return Arrays.copyOf(b, i);
    }

    private static byte[] tail(byte[] b, int n) { return Arrays.copyOfRange(b, b.length - n, b.length); }

    private static byte[] spkiHeader(String alg, int n) {
        try {
            byte[] enc = gen(alg).getPublic().getEncoded();
            return Arrays.copyOf(enc, enc.length - n);
        } catch (GeneralSecurityException e) { throw new RuntimeException(e); }
    }

    private static PublicKey publicKey(String alg, byte[] header, byte[] raw) throws GeneralSecurityException {
        byte[] spki = Arrays.copyOf(header, header.length + raw.length);
        System.arraycopy(raw, 0, spki, header.length, raw.length);
        return KeyFactory.getInstance(alg).generatePublic(new X509EncodedKeySpec(spki));
    }

    private static byte[] gcm(int mode, byte[] sk, byte[] nonce, byte[] in) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(sk, 0, 32, "AES"), new GCMParameterSpec(128, nonce));
        return c.doFinal(in);
    }

    static byte[] hmac(byte[] key, byte[]... parts) {
        try {
            Mac m = Mac.getInstance("HmacSHA384");
            m.init(new SecretKeySpec(key, "HmacSHA384"));
            for (byte[] p : parts) m.update(p);
            return m.doFinal();
        } catch (GeneralSecurityException e) { throw new RuntimeException(e); }
    }
}
