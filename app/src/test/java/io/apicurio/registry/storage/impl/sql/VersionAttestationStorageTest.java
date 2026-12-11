package io.apicurio.registry.storage.impl.sql;

import io.apicurio.registry.cdi.Current;
import io.apicurio.registry.content.ContentHandle;
import io.apicurio.registry.storage.RegistryStorage;
import io.apicurio.registry.storage.dto.ArtifactVersionMetaDataDto;
import io.apicurio.registry.storage.dto.ContentWrapperDto;
import io.apicurio.registry.storage.dto.EditableArtifactMetaDataDto;
import io.apicurio.registry.storage.dto.EditableVersionMetaDataDto;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Version attestations: recorded once per version and type, never replaced, not touched by metadata or
 * label updates, and removed with their version. Subclasses run the same tests on other storages.
 */
@QuarkusTest
public class VersionAttestationStorageTest {

    private static final String TYPE = "test.receipt";

    @Inject
    @Current
    RegistryStorage storage;

    private ArtifactVersionMetaDataDto createVersion(String group) {
        return storage.createArtifact(group, "artifact", "JSON", EditableArtifactMetaDataDto.builder().build(),
                "1", ContentWrapperDto.builder().content(ContentHandle.create("{\"type\":\"object\"}"))
                        .contentType("application/json").references(List.of()).build(),
                EditableVersionMetaDataDto.builder().build(), List.of(), false, false, "test").getValue();
    }

    @Test
    public void firstAttestationOfATypeStandsAndOthersAreSeparate() {
        long globalId = createVersion("attestation-" + UUID.randomUUID()).getGlobalId();

        assertNull(storage.getVersionAttestation(globalId, TYPE));
        storage.createVersionAttestation(globalId, TYPE, "{\"n\":1}");
        storage.createVersionAttestation(globalId, TYPE, "{\"n\":2}");
        storage.createVersionAttestation(globalId, "test.other", "{\"n\":3}");

        assertEquals("{\"n\":1}", storage.getVersionAttestation(globalId, TYPE));
        assertEquals("{\"n\":3}", storage.getVersionAttestation(globalId, "test.other"));
    }

    @Test
    public void metadataAndLabelUpdatesDoNotTouchAttestations() {
        String group = "attestation-" + UUID.randomUUID();
        long globalId = createVersion(group).getGlobalId();
        storage.createVersionAttestation(globalId, TYPE, "{\"n\":1}");

        storage.updateArtifactVersionMetaData(group, "artifact", "1", EditableVersionMetaDataDto.builder()
                .name("renamed").labels(Map.of(TYPE, "forged")).build());

        assertEquals("{\"n\":1}", storage.getVersionAttestation(globalId, TYPE));
    }

    @Test
    public void attestationsAreRemovedWithTheirVersion() {
        String group = "attestation-" + UUID.randomUUID();
        long globalId = createVersion(group).getGlobalId();
        storage.createVersionAttestation(globalId, TYPE, "{\"n\":1}");

        storage.deleteArtifact(group, "artifact");

        assertNull(storage.getVersionAttestation(globalId, TYPE));
    }
}
