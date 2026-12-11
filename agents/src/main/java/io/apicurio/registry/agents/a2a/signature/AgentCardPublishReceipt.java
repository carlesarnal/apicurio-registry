package io.apicurio.registry.agents.a2a.signature;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.apicurio.registry.agents.signature.SignerIdentity;
import io.quarkus.runtime.annotations.RegisterForReflection;

import java.util.List;

/**
 * What the registry verified when an Agent Card version was published: which signers' signatures
 * verified, with which algorithm, when, and for which coordinates and content. It is recorded once, as a
 * version attestation of type {@link #TYPE}, which no label or metadata update can change, so it still
 * says who signed the version after a key is rotated, removed or expires.
 * <p>
 * A receipt attests what was verified for these coordinates, not who uploaded the version: an Agent Card
 * signed for other coordinates verifies just the same when it is published here.
 * </p>
 *
 * @param verifiedOn when the signatures were verified, in milliseconds since the epoch
 * @param groupId the group of the version, {@code default} for the default group
 * @param artifactId the artifact of the version
 * @param version the version
 * @param globalId the global id of the version
 * @param contentSha256 the SHA-256 of the verified content, in hexadecimal
 * @param signers the signers whose signatures verified, in order
 */
@RegisterForReflection
public record AgentCardPublishReceipt(long verifiedOn, String groupId, String artifactId, String version,
        long globalId, String contentSha256, List<Signer> signers) {

    /** The type of the version attestation holding the receipt. */
    public static final String TYPE = "apicurio.a2a.signature-receipt";

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /**
     * A signer whose signature verified.
     *
     * @param keySet the id of the key set the verifying key came from
     * @param kid the {@code kid} of the verifying key
     * @param algorithm the JWS algorithm of the signature
     */
    @RegisterForReflection
    public record Signer(String keySet, String kid, String algorithm) {

        public String id() {
            return new SignerIdentity(keySet, kid).id();
        }
    }

    public String toJson() {
        try {
            return MAPPER.writeValueAsString(this);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @throws IllegalArgumentException if the JSON is not a receipt
     */
    public static AgentCardPublishReceipt fromJson(String json) {
        try {
            return MAPPER.readValue(json, AgentCardPublishReceipt.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("not an Agent Card publish receipt", e);
        }
    }
}
