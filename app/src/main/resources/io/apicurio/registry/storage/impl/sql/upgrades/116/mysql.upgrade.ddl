-- *********************************************************************
-- DDL for the Apicurio Registry - Database: mysql
-- Upgrade Script from 115 to 116
-- *********************************************************************
-- Re-index the structured content of Agent Cards, so the kid each signature claims (kind 'signer')
-- and the '<jku>#<kid>' signer identity of each signature naming a jku (kind 'signer-jku') are indexed
-- for Agent Cards stored before they were extracted.

-- Records, per version, the attestations the registry makes when it writes the version, such as the
-- verification receipt of a signed Agent Card. Not user-editable: no API changes or deletes them.
CREATE TABLE version_attestations (globalId BIGINT NOT NULL, attestationType VARCHAR(64) NOT NULL, attestation TEXT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL, PRIMARY KEY (globalId, attestationType)) DEFAULT CHARACTER SET ascii COLLATE ascii_general_ci;
ALTER TABLE version_attestations ADD CONSTRAINT FK_version_attestations_1 FOREIGN KEY (globalId) REFERENCES versions (globalId) ON DELETE CASCADE;

UPGRADER:io.apicurio.registry.storage.impl.sql.upgrader.AgentCardStructuredContentUpgrader;

UPDATE apicurio SET propValue = 116 WHERE propName = 'db_version';
