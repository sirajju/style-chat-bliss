// Host-JVM verification only: NOT an Android production crypto implementation.
// No real keys, network calls, or persistence. Uses the same JCA primitives as a future native client.
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.spec.*;
import java.math.BigInteger;
import java.util.*;
import java.util.regex.*;
import javax.crypto.*;
import javax.crypto.spec.*;

public class HistoricalRecoveryProbe {
    record Recovery(String id, PrivateKey key, byte[] publicKey) {}
    static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    static byte[] url(String s) { return Base64.getUrlDecoder().decode(s); }
    static byte[] std(String s) { return Base64.getDecoder().decode(s); }
    static String url(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
    static String get(Properties p, String key) {
        return Objects.requireNonNull(p.getProperty(key), key);
    }
    static void require(boolean condition, String reason) throws GeneralSecurityException {
        if (!condition) throw new GeneralSecurityException(reason);
    }
    static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
    static PublicKey publicKey(byte[] raw) throws GeneralSecurityException {
        require(raw.length == 65 && raw[0] == 4, "invalid P-256 point");
        AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
        params.init(new ECGenParameterSpec("secp256r1"));
        ECPoint point = new ECPoint(new BigInteger(1, Arrays.copyOfRange(raw, 1, 33)),
            new BigInteger(1, Arrays.copyOfRange(raw, 33, 65)));
        return KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, params.getParameterSpec(ECParameterSpec.class)));
    }
    static byte[] aes(byte[] key, byte[] iv, String aad, byte[] ct) throws GeneralSecurityException {
        require(key.length == 32 && iv.length == 12 && ct.length >= 16, "invalid GCM parameters");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key,"AES"), new GCMParameterSpec(128,iv));
        cipher.updateAAD(utf(aad));
        return cipher.doFinal(ct);
    }
    static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key,"HmacSHA256"));
        return mac.doFinal(data);
    }
    static byte[] wrapKey(Recovery recovery, byte[] epk) throws GeneralSecurityException {
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(recovery.key());
        agreement.doPhase(publicKey(epk),true);
        byte[] secret = agreement.generateSecret();
        try {
            byte[] prk = hmac(concat(epk,recovery.publicKey()),secret);
            try { return hmac(prk,concat(utf("bliss-e2ee-v1 wrap"),new byte[]{1})); }
            finally { Arrays.fill(prk,(byte)0); }
        } finally { Arrays.fill(secret,(byte)0); }
    }
    // IEEE P1363 raw r||s to ASN.1 DER used by Android/JCA.
    static byte[] der(byte[] raw) throws GeneralSecurityException {
        require(raw.length == 64,"invalid signature length");
        byte[] r = new BigInteger(1,Arrays.copyOfRange(raw,0,32)).toByteArray();
        byte[] s = new BigInteger(1,Arrays.copyOfRange(raw,32,64)).toByteArray();
        return concat(new byte[]{0x30,(byte)(4+r.length+s.length),0x02,(byte)r.length},
            concat(r,concat(new byte[]{0x02,(byte)s.length},s)));
    }
    static Recovery open(Properties p, String group, String owner, String code) throws GeneralSecurityException {
        String normalized = code.toUpperCase(Locale.ROOT).replaceAll("[\\s-]","").replace('O','0').replace('I','1').replace('L','1');
        require(normalized.matches("[0123456789ABCDEFGHJKMNPQRSTVWXYZ]{24}"),"invalid recovery code");
        int iter = Integer.parseInt(get(p,group+".iter"));
        require(get(p,group+".v").equals("1") && iter >= 100000 && iter <= 5000000,"unsupported recovery version");
        PBEKeySpec spec = new PBEKeySpec(normalized.toCharArray(),url(get(p,group+".salt")),iter,256);
        byte[] key;
        try { key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
        byte[] plain;
        try { plain = aes(key,url(get(p,group+".iv")),"bliss-e2ee-v1 recovery|"+owner,url(get(p,group+".ct"))); }
        finally { Arrays.fill(key,(byte)0); }
        try {
            // The fixture generator's exact sealed JSON shape, not a general-purpose parser.
            Matcher m = Pattern.compile("\\{\"k\":\"([A-Za-z0-9_-]+)\",\"p\":\"([A-Za-z0-9_-]+)\"\\}").matcher(new String(plain,StandardCharsets.UTF_8));
            require(m.matches(),"unexpected sealed recovery key shape");
            byte[] raw = url(m.group(2)), pkcs8 = url(m.group(1));
            require(MessageDigest.isEqual(raw,url(get(p,group+".enc"))),"registered recovery key mismatch");
            publicKey(raw);
            try {
                return new Recovery(get(p,group+".id"),KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(pkcs8)),raw);
            } finally { Arrays.fill(pkcs8,(byte)0); }
        } finally { Arrays.fill(plain,(byte)0); }
    }
    static byte[] decrypt(Properties p, String row, String chat, Recovery recovery) throws GeneralSecurityException {
        require(get(p,row+".v").equals("1"),"corrupt");
        String sender = get(p,row+".s");
        require(sender.equals(get(p,"sender.id")),"unknown-sender");
        String epk = get(p,row+".epk"), iv=get(p,row+".iv"), ct=get(p,row+".ct");
        String[] wraps = get(p,row+".k").split(",");
        Arrays.sort(wraps); // fixture device IDs are fixed-length lowercase hex; same order as WebCrypto.
        String message = String.join("|","bliss-e2ee-v1",chat,sender,epk,iv,ct,String.join(",",wraps));
        Signature verify = Signature.getInstance("SHA256withECDSA");
        verify.initVerify(publicKey(url(get(p,"sender.sig"))));
        verify.update(utf(message));
        require(verify.verify(der(url(get(p,row+".sig")))),"bad-signature");
        String[] mine = null;
        Set<String> ids = new HashSet<>();
        for (String wrap : wraps) {
            String[] parts = wrap.split("\\.",-1);
            require(parts.length == 3 && ids.add(parts[0]),"invalid recipient");
            if (parts[0].equals(recovery.id())) mine = parts;
        }
        require(mine != null,"not-for-device");
        byte[] kek = wrapKey(recovery,url(epk));
        byte[] content;
        try { content = aes(kek,url(mine[1]),mine[0],url(mine[2])); }
        finally { Arrays.fill(kek,(byte)0); }
        try { return aes(content,url(iv),"bliss-e2ee-v1|"+chat+"|"+sender,url(ct)); }
        finally { Arrays.fill(content,(byte)0); }
    }
    interface Checked { void run() throws Exception; }
    static void rejected(String expected, Checked check) throws Exception {
        try { check.run(); }
        catch (GeneralSecurityException e) {
            if (expected != null && !expected.equals(e.getMessage())) throw new AssertionError("Wrong rejection: "+expected,e);
            return;
        }
        throw new AssertionError("Expected rejection: "+expected);
    }
    static Properties changed(Properties p,String k,String v) {
        Properties copy=new Properties(); copy.putAll(p); copy.setProperty(k,v); return copy;
    }
    static String flipped(String s) {
        byte[] bytes=url(s); bytes[0]^=1; return url(bytes);
    }
    static String field(String json,String name) throws GeneralSecurityException {
        Matcher m=Pattern.compile("\""+name+"\":\"([A-Za-z0-9+/=]+)\"").matcher(json);
        require(m.find(),"missing media key field");
        return m.group(1);
    }
    public static void main(String[] args) throws Exception {
        Properties p=new Properties();
        try (InputStream in=Files.newInputStream(Path.of(args[0]))) { p.load(in); }
        require("1".equals(get(p,"version")),"unsupported fixture");
        String owner=get(p,"owner"),chat=get(p,"chat"),code=get(p,"recovery.code");
        Recovery original=open(p,"recovery",owner,code.toLowerCase(Locale.ROOT).replace('-',' '));
        Recovery rotated=open(p,"rotated",owner,get(p,"rotated.code"));
        byte[] historical=decrypt(p,"covered",chat,original);
        require(Arrays.equals(historical,url(get(p,"covered.expected"))),"historical plaintext mismatch");
        require(Arrays.equals(decrypt(p,"after",chat,rotated),url(get(p,"after.expected"))),"rotated plaintext mismatch");
        rejected("not-for-device",()->decrypt(p,"before",chat,original));
        rejected("not-for-device",()->decrypt(p,"covered",chat,rotated));
        rejected("not-for-device",()->decrypt(p,"after",chat,original));
        rejected("bad-signature",()->decrypt(p,"covered","other-chat",original));
        rejected("bad-signature",()->decrypt(changed(p,"covered.ct",flipped(get(p,"covered.ct"))),"covered",chat,original));
        rejected("unknown-sender",()->decrypt(changed(p,"covered.s","another-sender"),"covered",chat,original));
        rejected("corrupt",()->decrypt(changed(p,"covered.v","2"),"covered",chat,original));
        String[] wraps=get(p,"covered.k").split(",");
        String[] parts=wraps[0].split("\\.");
        parts[2]=flipped(parts[2]); wraps[0]=String.join(".",parts);
        rejected("bad-signature",()->decrypt(changed(p,"covered.k",String.join(",",wraps)),"covered",chat,original));
        rejected(null,()->open(p,"recovery","wrong-owner",code));
        String wrongCode=(code.startsWith("0")?"1":"0")+code.substring(1);
        rejected(null,()->open(p,"recovery",owner,wrongCode));
        rejected("registered recovery key mismatch",()->open(changed(p,"recovery.enc",get(p,"rotated.enc")),"recovery",owner,code));
        String payload=new String(historical,StandardCharsets.UTF_8);
        byte[] key=std(field(payload,"k")),iv=std(field(payload,"iv")),cipher=std(get(p,"media.cipher"));
        try {
            require(Arrays.equals(aes(key,iv,"bliss-e2ee-v1 media",cipher),std(get(p,"media.expected"))),"historical media mismatch");
            cipher[cipher.length-1]^=1;
            rejected(null,()->aes(key,iv,"bliss-e2ee-v1 media",cipher));
        } finally { Arrays.fill(key,(byte)0); Arrays.fill(historical,(byte)0); }
        System.out.println("PASS: synthetic historical recovery, rotation boundaries, signature/AAD, and authenticated media");
    }
}
