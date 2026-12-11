package io.apicurio.registry.agents.a2a.signature;

import io.apicurio.registry.agents.signature.SignerIdentity;
import io.apicurio.registry.storage.dto.ArtifactVersionMetaDataDto;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AgentCardPublishReceiptTest {

    private static final String CARD = "{\"name\":\"Agent\"}";

    private static ArtifactVersionMetaDataDto version(String groupId) {
        return ArtifactVersionMetaDataDto.builder().groupId(groupId).artifactId("agent").version("3")
                .globalId(42L).artifactType("AGENT_CARD").build();
    }

    @Test
    void receiptListsOnlyTheVerifiedSignersWithTheirAlgorithmAndTheCoordinates() {
        SignerIdentity signer = new SignerIdentity("https://keys.example.com/jwks.json", "kid-1");
        AgentCardSignatureVerifier.Result result = new AgentCardSignatureVerifier.Result(true, true, List.of(
                new AgentCardSignatureVerifier.SignatureOutcome(0, "other", "ES256", null,
                        AgentCardSignatureVerifier.Failure.UNKNOWN_KEY),
                new AgentCardSignatureVerifier.SignatureOutcome(1, "kid-1", "EdDSA", signer, null),
                new AgentCardSignatureVerifier.SignatureOutcome(2, "kid-1", "EdDSA", signer, null)));

        AgentCardPublishReceipt receipt = AgentCardSignatureReceiptDecorator.receipt(version(null), CARD, result,
                1_700_000_000_000L);

        assertEquals(new AgentCardPublishReceipt(1_700_000_000_000L, "default", "agent", "3", 42L,
                DigestUtils.sha256Hex(CARD), List.of(new AgentCardPublishReceipt.Signer(
                        "https://keys.example.com/jwks.json", "kid-1", "EdDSA"))), receipt);
        assertEquals("https://keys.example.com/jwks.json#kid-1", receipt.signers().get(0).id());
    }

    @Test
    void noReceiptWhenNoSignatureVerified() {
        AgentCardSignatureVerifier.Result result = new AgentCardSignatureVerifier.Result(true, true, List.of(
                new AgentCardSignatureVerifier.SignatureOutcome(0, "kid", "ES256", null,
                        AgentCardSignatureVerifier.Failure.INVALID_SIGNATURE)));

        assertNull(AgentCardSignatureReceiptDecorator.receipt(version("g"), CARD, result, 1L));
        assertNull(AgentCardSignatureReceiptDecorator.receipt(version("g"), CARD,
                new AgentCardSignatureVerifier.Result(false, true, List.of()), 1L));
    }

    @Test
    void jsonRoundTrips() {
        AgentCardPublishReceipt receipt = new AgentCardPublishReceipt(5L, "g", "a", "1", 7L, "abc",
                List.of(new AgentCardPublishReceipt.Signer("https://k.example.com/jwks", "kid", "PS256")));

        assertEquals(receipt, AgentCardPublishReceipt.fromJson(receipt.toJson()));
        assertThrows(IllegalArgumentException.class, () -> AgentCardPublishReceipt.fromJson("not json"));
    }
}
