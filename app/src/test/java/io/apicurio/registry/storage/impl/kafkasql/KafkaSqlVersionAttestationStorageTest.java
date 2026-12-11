package io.apicurio.registry.storage.impl.kafkasql;

import io.apicurio.registry.storage.impl.sql.VersionAttestationStorageTest;
import io.apicurio.registry.utils.tests.KafkasqlTestProfile;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

/**
 * Version attestations on KafkaSQL, where they are written through the journal.
 */
@QuarkusTest
@TestProfile(KafkasqlTestProfile.class)
public class KafkaSqlVersionAttestationStorageTest extends VersionAttestationStorageTest {
}
