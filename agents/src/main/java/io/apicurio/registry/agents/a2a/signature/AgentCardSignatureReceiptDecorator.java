package io.apicurio.registry.agents.a2a.signature;

import io.apicurio.registry.model.GroupId;
import io.apicurio.registry.storage.RegistryStorage;
import io.apicurio.registry.storage.decorator.RegistryStorageDecoratorBase;
import io.apicurio.registry.storage.decorator.RegistryStorageDecoratorOrderConstants;
import io.apicurio.registry.storage.dto.ArtifactMetaDataDto;
import io.apicurio.registry.storage.dto.ArtifactVersionMetaDataDto;
import io.apicurio.registry.storage.dto.ContentWrapperDto;
import io.apicurio.registry.storage.dto.EditableArtifactMetaDataDto;
import io.apicurio.registry.storage.dto.EditableVersionMetaDataDto;
import io.apicurio.registry.storage.error.RegistryStorageException;
import io.apicurio.registry.types.ArtifactType;
import io.apicurio.registry.types.VersionState;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.apache.commons.codec.digest.DigestUtils;
import org.apache.commons.lang3.tuple.Pair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Records an {@link AgentCardPublishReceipt} when an Agent Card version whose signatures verify is
 * published: created with an artifact, added as a new version, or published from a draft. Being a storage
 * decorator, it sees every API that writes versions (v3, v2, Confluent-compatible, agent inventory
 * synchronization) and the global id each version was given.
 * <p>
 * The signatures are verified again once the version is stored, against the same cached keys the write
 * policy just used, and the receipt is written through the storage, so KafkaSQL journals it and replays
 * the receipt computed here rather than verifying again. A receipt that cannot be recorded is logged and
 * the write still succeeds, since the version is already stored: a version without a receipt is not
 * thereby unsigned. Dry runs and drafts record nothing, nor does data import, which does not go through
 * these methods.
 * </p>
 * <p>
 * Enabled only when the signature policy is on and trusted keys are configured, so in {@code off} mode
 * writes still never fetch a key set.
 * </p>
 */
@ApplicationScoped
public class AgentCardSignatureReceiptDecorator extends RegistryStorageDecoratorBase {

    private static final Logger log = LoggerFactory.getLogger(AgentCardSignatureReceiptDecorator.class);

    @Inject
    AgentCardSignatureConfig config;

    @Inject
    AgentCardSignatureService signatureService;

    @Override
    public boolean isEnabled() {
        return config.getMode() != AgentCardSignatureConfig.Mode.OFF && config.isVerificationConfigured();
    }

    @Override
    public int order() {
        return RegistryStorageDecoratorOrderConstants.VERSION_ATTESTATION_DECORATOR;
    }

    public Pair<ArtifactMetaDataDto, ArtifactVersionMetaDataDto> createArtifact(String groupId, String artifactId,
            String artifactType, EditableArtifactMetaDataDto artifactMetaData, String version,
            ContentWrapperDto versionContent, EditableVersionMetaDataDto versionMetaData,
            List<String> versionBranches, boolean versionIsDraft, boolean dryRun, String owner)
            throws RegistryStorageException {
        Pair<ArtifactMetaDataDto, ArtifactVersionMetaDataDto> created = delegate.createArtifact(groupId,
                artifactId, artifactType, artifactMetaData, version, versionContent, versionMetaData,
                versionBranches, versionIsDraft, dryRun, owner);
        if (!dryRun && !versionIsDraft && versionContent != null && created != null) {
            recordReceipt(created.getValue(), versionContent);
        }
        return created;
    }

    public ArtifactVersionMetaDataDto createArtifactVersion(String groupId, String artifactId, String version,
            String artifactType, ContentWrapperDto content, EditableVersionMetaDataDto metaData,
            List<String> branches, boolean isDraft, boolean dryRun, String owner)
            throws RegistryStorageException {
        ArtifactVersionMetaDataDto created = delegate.createArtifactVersion(groupId, artifactId, version,
                artifactType, content, metaData, branches, isDraft, dryRun, owner);
        if (!dryRun && !isDraft && content != null) {
            recordReceipt(created, content);
        }
        return created;
    }

    public void updateArtifactVersionState(String groupId, String artifactId, String version,
            VersionState newState, boolean dryRun) {
        boolean publishesDraft = !dryRun && newState != VersionState.DRAFT && newState != VersionState.DISABLED
                && delegate.getArtifactVersionState(groupId, artifactId, version) == VersionState.DRAFT;
        delegate.updateArtifactVersionState(groupId, artifactId, version, newState, dryRun);
        if (publishesDraft) {
            ArtifactVersionMetaDataDto published = delegate.getArtifactVersionMetaData(groupId, artifactId,
                    version);
            if (ArtifactType.AGENT_CARD.equals(published.getArtifactType())) {
                recordReceipt(published, ContentWrapperDto.builder()
                        .content(delegate.getArtifactVersionContent(published.getGlobalId()).getContent())
                        .build());
            }
        }
    }

    /**
     * Uses the type of the stored version, not the type the caller passed: the Confluent-compatible API
     * passes the type it inferred from the content.
     */
    private void recordReceipt(ArtifactVersionMetaDataDto stored, ContentWrapperDto content) {
        if (stored == null || !ArtifactType.AGENT_CARD.equals(stored.getArtifactType())
                || content.getContent() == null) {
            return;
        }
        try {
            String cardJson = content.getContent().content();
            AgentCardPublishReceipt receipt = receipt(stored, cardJson,
                    signatureService.verify(cardJson), System.currentTimeMillis());
            if (receipt != null) {
                delegate.createVersionAttestation(stored.getGlobalId(), AgentCardPublishReceipt.TYPE,
                        receipt.toJson());
            }
        } catch (RuntimeException e) {
            log.warn("Could not record the signature receipt of Agent Card {}/{} version {}: {}",
                    stored.getGroupId(), stored.getArtifactId(), stored.getVersion(), e.getMessage());
        }
    }

    /**
     * @return the receipt of the verified signatures, or {@code null} if none verified
     */
    static AgentCardPublishReceipt receipt(ArtifactVersionMetaDataDto stored, String cardJson,
            AgentCardSignatureVerifier.Result result, long now) {
        List<AgentCardPublishReceipt.Signer> signers = result.outcomes().stream()
                .filter(AgentCardSignatureVerifier.SignatureOutcome::verified)
                .map(outcome -> new AgentCardPublishReceipt.Signer(outcome.signer().keySet(),
                        outcome.signer().kid(), outcome.alg()))
                .distinct().toList();
        if (signers.isEmpty()) {
            return null;
        }
        return new AgentCardPublishReceipt(now, new GroupId(stored.getGroupId()).getRawGroupIdWithDefaultString(),
                stored.getArtifactId(), stored.getVersion(), stored.getGlobalId(), DigestUtils.sha256Hex(cardJson),
                signers);
    }

    /**
     * @return the receipt recorded for the version, or {@code null} if there is none or it is unreadable
     */
    public static AgentCardPublishReceipt find(RegistryStorage storage, long globalId) {
        String json = storage.getVersionAttestation(globalId, AgentCardPublishReceipt.TYPE);
        if (json == null) {
            return null;
        }
        try {
            return AgentCardPublishReceipt.fromJson(json);
        } catch (IllegalArgumentException e) {
            log.warn("Ignoring an unreadable Agent Card signature receipt for global id {}", globalId);
            return null;
        }
    }
}
