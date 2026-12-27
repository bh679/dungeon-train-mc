package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;

/** Builds relay-style {@code {signed, sig}} answers for tests, as {@code restore-signing.js signDoc} does. */
public final class SignedRelayDocTestSupport {

    private SignedRelayDocTestSupport() {}

    public static KeyPair keys() throws Exception {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    }

    /** {@code {first:true, signed, sig}} over {@code {v:1, kind, uuid, exp, doc}}. */
    public static JsonObject answer(KeyPair keys, String kind, String uuid, long exp, JsonObject doc) throws Exception {
        JsonObject s = new JsonObject();
        s.addProperty("v", 1);
        s.addProperty("kind", kind);
        s.addProperty("uuid", uuid);
        s.addProperty("exp", exp);
        s.add("doc", doc);
        String signed = s.toString();
        Signature sig = Signature.getInstance("Ed25519");
        sig.initSign(keys.getPrivate());
        sig.update(signed.getBytes(StandardCharsets.UTF_8));
        JsonObject out = new JsonObject();
        out.addProperty("ok", true);
        out.addProperty("first", true);
        out.addProperty("signed", signed);
        out.addProperty("sig", Base64.getEncoder().encodeToString(sig.sign()));
        return out;
    }
}
