-- ClickHouse base-table migration file.
--
-- Format: one section per db_schema_version, applied strictly in ascending order by
-- migrate_db.py (see migrate_db.py in this directory for the runner).
--
--   ## db_schema_version: <version>
--   ## description: <one line>
--   <SQL statements for this section>
--
-- Rules for writing a section:
--   1. Sections should be idempotent wherever possible (IF EXISTS / IF NOT EXISTS) — ClickHouse
--      has no transactions, so a crash mid-section ideally leaves it safe to re-run from the top.
--      Not always achievable; use judgment, and note in the description when a section isn't.
--   2. Never DROP a column in the same section that reads from it.
--   3. For ORDER BY / primary-key changes: create a new table, INSERT ... SELECT, RENAME —
--      ClickHouse cannot ALTER these in place.
--   4. Don't write db_schema_version updates yourself — migrate_db.py advances
--      info.db_schema_version automatically after a section's SQL succeeds (and waits for that
--      and any other mutations the section triggered to finish before treating it as applied).
--   5. If a section changes a table that feeds a derived table (see
--      db-scripts/clickhouse/populate_derived_tables.sql), no extra bookkeeping is needed here —
--      run migrate_db.py with --populate-derived-tables and it repopulates derived tables
--      automatically after any migration that actually applied something.
--
-- Sections for versions already recorded in the target database's info.db_schema_version are
-- skipped automatically — do not remove or renumber old sections once released.

## db_schema_version: 3.0.0
## description: ClickHouse-native migration era begins; collapse derived_table_schema_version into db_schema_version
ALTER TABLE info DROP COLUMN IF EXISTS derived_table_schema_version;

## db_schema_version: 3.1.0
## description: Add unified resource table and backfill from legacy resource_sample/patient/study tables
CREATE TABLE IF NOT EXISTS resource (
    `internal_id` Int64,
    `resource_id` String,
    `cancer_study_id` Int64,
    `resource_scope` String,
    `patient_id` Nullable(String),
    `sample_id` Nullable(String),
    `url` String,
    `display_name` Nullable(String),
    `metadata` Nullable(String)
) ENGINE = MergeTree ORDER BY (cancer_study_id, resource_id, patient_id, sample_id, internal_id)
  SETTINGS allow_nullable_key = 1;

-- create source tables in case this is a re-attempt at migration and they are missing
CREATE TABLE IF NOT EXISTS resource_sample (`internal_id` Int64, `resource_id` String, `url` String) ENGINE = MergeTree ORDER BY (internal_id, resource_id, url);
CREATE TABLE IF NOT EXISTS resource_patient (`internal_id` Int64, `resource_id` String, `url` String) ENGINE = MergeTree ORDER BY (internal_id, resource_id, url);
CREATE TABLE IF NOT EXISTS resource_study (`internal_id` Int64, `resource_id` String, `url` String) ENGINE = MergeTree ORDER BY (internal_id, resource_id, url);

-- Fail before anything is written if a legacy row references a sample, patient or study that is
-- not present. The backfills below join on those tables, so such a row is dropped rather than
-- migrated, and the DROPs at the end remove the only copy.
SELECT throwIf(
    (SELECT count() FROM resource_sample) != (
        SELECT count()
        FROM resource_sample rs
        INNER JOIN sample s ON rs.internal_id = s.internal_id
        INNER JOIN patient p ON s.patient_id = p.internal_id
        INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id),
    'resource_sample holds rows whose sample, patient or study is missing; load them before migrating'
);
SELECT throwIf(
    (SELECT count() FROM resource_patient) != (
        SELECT count()
        FROM resource_patient rp
        INNER JOIN patient pt ON rp.internal_id = pt.internal_id
        INNER JOIN cancer_study cs ON pt.cancer_study_id = cs.cancer_study_id),
    'resource_patient holds rows whose patient or study is missing; load them before migrating'
);
SELECT throwIf(
    (SELECT count() FROM resource_study) != (
        SELECT count()
        FROM resource_study rst
        INNER JOIN cancer_study cs ON rst.internal_id = cs.cancer_study_id),
    'resource_study holds rows whose study is missing; load it before migrating'
);

INSERT INTO resource
    (internal_id, resource_id, cancer_study_id, resource_scope,
     patient_id, sample_id, url, display_name, metadata)
SELECT
    (SELECT ifNull(max(r.internal_id), 0) FROM resource r) + row_number() OVER (),
    rs.resource_id,
    cs.cancer_study_id,
    'SAMPLE',
    p.stable_id,
    s.stable_id,
    rs.url,
    NULL, NULL
FROM resource_sample rs
INNER JOIN sample       s  ON rs.internal_id    = s.internal_id
INNER JOIN patient      p  ON s.patient_id      = p.internal_id
INNER JOIN cancer_study cs ON p.cancer_study_id = cs.cancer_study_id
WHERE (cs.cancer_study_id, rs.resource_id, s.stable_id, rs.url) NOT IN (
    SELECT (cancer_study_id, resource_id, sample_id, url) FROM resource WHERE resource_scope = 'SAMPLE'
);

INSERT INTO resource
    (internal_id, resource_id, cancer_study_id, resource_scope,
     patient_id, sample_id, url, display_name, metadata)
SELECT
    (SELECT ifNull(max(r.internal_id), 0) FROM resource r) + row_number() OVER (),
    rp.resource_id,
    cs.cancer_study_id,
    'PATIENT',
    pt.stable_id,
    NULL,
    rp.url,
    NULL, NULL
FROM resource_patient rp
INNER JOIN patient      pt ON rp.internal_id     = pt.internal_id
INNER JOIN cancer_study cs ON pt.cancer_study_id = cs.cancer_study_id
WHERE (cs.cancer_study_id, rp.resource_id, pt.stable_id, rp.url) NOT IN (
    SELECT (cancer_study_id, resource_id, patient_id, url) FROM resource WHERE resource_scope = 'PATIENT'
);

INSERT INTO resource
    (internal_id, resource_id, cancer_study_id, resource_scope,
     patient_id, sample_id, url, display_name, metadata)
SELECT
    (SELECT ifNull(max(r.internal_id), 0) FROM resource r) + row_number() OVER (),
    rst.resource_id,
    rst.internal_id,
    'STUDY',
    NULL, NULL,
    rst.url,
    NULL, NULL
FROM resource_study rst
WHERE (rst.internal_id, rst.resource_id, rst.url) NOT IN (
    SELECT (cancer_study_id, resource_id, url) FROM resource WHERE resource_scope = 'STUDY'
);

-- Fail if rows are not each assigned a unique internal_id
SELECT throwIf(
    count() != uniqExact(internal_id),
    'resource backfill produced duplicate internal_id values'
) FROM resource;

DROP TABLE IF EXISTS resource_sample;
DROP TABLE IF EXISTS resource_patient;
DROP TABLE IF EXISTS resource_study;

## db_schema_version: 3.2.0
## description: Add TTL-backed cohort_cache table for materializing filtered Study View cohorts
CREATE TABLE IF NOT EXISTS cohort_cache (
    `cohort_key` String,
    `sample_unique_id` String,
    `expires_at` DateTime
) ENGINE = MergeTree()
PARTITION BY toStartOfHour(expires_at)
ORDER BY (cohort_key, sample_unique_id)
TTL expires_at DELETE
SETTINGS ttl_only_drop_parts = 1;

## db_schema_version: 3.3.0
## description: Realign ORDER BY PKs, add precomputed numeric/NA/lowercase derived columns, LowCardinality strings, and Delta/ZSTD codecs

-- 1. Realign copy_number_seg ORDER BY + LowCardinality(chr) + Delta/ZSTD codecs on coordinates
DROP TABLE IF EXISTS copy_number_seg_v330;
CREATE TABLE copy_number_seg_v330 (
    `seg_id` Int64,
    `cancer_study_id` Int64,
    `sample_id` Int64,
    `chr` LowCardinality(String),
    `start` Int64 CODEC(Delta, ZSTD),
    `end` Int64 CODEC(Delta, ZSTD),
    `num_probes` Int64,
    `segment_mean` Float64
) ENGINE = MergeTree
ORDER BY (cancer_study_id, sample_id, chr, start);

INSERT INTO copy_number_seg_v330
SELECT seg_id, cancer_study_id, sample_id, chr, start, end, num_probes, segment_mean
FROM copy_number_seg;

EXCHANGE TABLES copy_number_seg AND copy_number_seg_v330;
DROP TABLE IF EXISTS copy_number_seg_v330;

-- 2. Realign sample_to_gene_panel_derived ORDER BY for study/alteration_type PK pruning
DROP TABLE IF EXISTS sample_to_gene_panel_derived_v330;
CREATE TABLE sample_to_gene_panel_derived_v330 (
    sample_unique_id String,
    alteration_type LowCardinality(String),
    gene_panel_id LowCardinality(String),
    cancer_study_identifier LowCardinality(String),
    genetic_profile_id LowCardinality(String)
) ENGINE = MergeTree()
ORDER BY (cancer_study_identifier, alteration_type, genetic_profile_id, gene_panel_id, sample_unique_id);

INSERT INTO sample_to_gene_panel_derived_v330
SELECT sample_unique_id, alteration_type, gene_panel_id, cancer_study_identifier, genetic_profile_id
FROM sample_to_gene_panel_derived;

EXCHANGE TABLES sample_to_gene_panel_derived AND sample_to_gene_panel_derived_v330;
DROP TABLE IF EXISTS sample_to_gene_panel_derived_v330;

-- 3. Realign genomic_event_derived ORDER BY + LowCardinality + precomputed lowercase filter columns
DROP TABLE IF EXISTS genomic_event_derived_v330;
CREATE TABLE genomic_event_derived_v330 (
    sample_unique_id String,
    hugo_gene_symbol LowCardinality(String),
    entrez_gene_id Int32,
    gene_panel_stable_id LowCardinality(String),
    cancer_study_identifier LowCardinality(String),
    genetic_profile_stable_id LowCardinality(String),
    variant_type LowCardinality(String),
    mutation_variant String,
    mutation_type LowCardinality(String),
    mutation_status LowCardinality(String),
    mutation_status_lower LowCardinality(String),
    driver_filter LowCardinality(String),
    driver_filter_lower LowCardinality(String),
    driver_filter_annotation String,
    driver_tiers_filter LowCardinality(String),
    driver_tiers_filter_lower LowCardinality(String),
    driver_tiers_filter_annotation String,
    cna_alteration Nullable(Int8),
    cna_cytoband LowCardinality(String),
    sv_event_info String,
    patient_unique_id String,
    off_panel Boolean DEFAULT FALSE
) ENGINE = MergeTree
ORDER BY (cancer_study_identifier, variant_type, genetic_profile_stable_id, entrez_gene_id, hugo_gene_symbol, sample_unique_id);

INSERT INTO genomic_event_derived_v330
SELECT
    sample_unique_id,
    hugo_gene_symbol,
    entrez_gene_id,
    gene_panel_stable_id,
    cancer_study_identifier,
    genetic_profile_stable_id,
    variant_type,
    mutation_variant,
    mutation_type,
    mutation_status,
    lowerUTF8(mutation_status) AS mutation_status_lower,
    driver_filter,
    lowerUTF8(driver_filter) AS driver_filter_lower,
    driver_filter_annotation,
    driver_tiers_filter,
    lowerUTF8(driver_tiers_filter) AS driver_tiers_filter_lower,
    driver_tiers_filter_annotation,
    cna_alteration,
    cna_cytoband,
    sv_event_info,
    patient_unique_id,
    off_panel
FROM genomic_event_derived;

EXCHANGE TABLES genomic_event_derived AND genomic_event_derived_v330;
DROP TABLE IF EXISTS genomic_event_derived_v330;

-- 4. Add event_type_lower and realign clinical_event_data_derived ORDER BY
DROP TABLE IF EXISTS clinical_event_data_derived_v330;
CREATE TABLE clinical_event_data_derived_v330 (
    patient_unique_id String,
    key String,
    value String,
    start_date Int32,
    stop_date Int32 DEFAULT 0,
    event_type LowCardinality(String),
    event_type_lower LowCardinality(String),
    cancer_study_identifier LowCardinality(String)
) ENGINE = MergeTree
ORDER BY (cancer_study_identifier, event_type_lower, patient_unique_id);

INSERT INTO clinical_event_data_derived_v330
SELECT
    patient_unique_id,
    key,
    value,
    start_date,
    stop_date,
    event_type,
    lowerUTF8(event_type) AS event_type_lower,
    cancer_study_identifier
FROM clinical_event_data_derived;

EXCHANGE TABLES clinical_event_data_derived AND clinical_event_data_derived_v330;
DROP TABLE IF EXISTS clinical_event_data_derived_v330;

-- 5. Add precomputed attribute_value_num and is_na to clinical_data_derived
DROP TABLE IF EXISTS clinical_data_derived_v330;
CREATE TABLE clinical_data_derived_v330 (
    internal_id Int,
    sample_unique_id String,
    patient_unique_id String,
    attribute_name LowCardinality(String),
    attribute_value String,
    attribute_value_num Nullable(Float64),
    is_na UInt8,
    cancer_study_identifier LowCardinality(String),
    type LowCardinality(String)
) ENGINE = MergeTree
ORDER BY (cancer_study_identifier, type, attribute_name, sample_unique_id);

INSERT INTO clinical_data_derived_v330
SELECT
    internal_id,
    sample_unique_id,
    patient_unique_id,
    attribute_name,
    attribute_value,
    multiIf(
        startsWith(attribute_value, '<=') OR startsWith(attribute_value, '>='), toFloat64OrNull(substring(attribute_value, 3)),
        startsWith(attribute_value, '<'), toFloat64OrNull(substring(attribute_value, 2)) - exp(-10),
        startsWith(attribute_value, '>'), toFloat64OrNull(substring(attribute_value, 2)) + exp(-10),
        toFloat64OrNull(attribute_value)
    ) AS attribute_value_num,
    toUInt8(attribute_value = '' OR upperUTF8(attribute_value) IN ('NA', 'NAN', 'N/A')) AS is_na,
    cancer_study_identifier,
    type
FROM clinical_data_derived;

EXCHANGE TABLES clinical_data_derived AND clinical_data_derived_v330;
DROP TABLE IF EXISTS clinical_data_derived_v330;

-- 6. Add LowCardinality(hugo_gene_symbol), alteration_value_num, and is_na to genetic_alteration_derived
DROP TABLE IF EXISTS genetic_alteration_derived_v330;
CREATE TABLE genetic_alteration_derived_v330 (
    sample_unique_id String,
    cancer_study_identifier LowCardinality(String),
    hugo_gene_symbol LowCardinality(String),
    profile_type LowCardinality(String),
    alteration_value Nullable(String),
    alteration_value_num Nullable(Float64),
    is_na UInt8
) ENGINE = MergeTree()
ORDER BY (cancer_study_identifier, hugo_gene_symbol, profile_type, sample_unique_id);

INSERT INTO genetic_alteration_derived_v330
SELECT
    sample_unique_id,
    cancer_study_identifier,
    hugo_gene_symbol,
    profile_type,
    alteration_value,
    multiIf(
        startsWith(ifNull(alteration_value, ''), '<=') OR startsWith(ifNull(alteration_value, ''), '>='), toFloat64OrNull(substring(ifNull(alteration_value, ''), 3)),
        startsWith(ifNull(alteration_value, ''), '<'), toFloat64OrNull(substring(ifNull(alteration_value, ''), 2)) - exp(-10),
        startsWith(ifNull(alteration_value, ''), '>'), toFloat64OrNull(substring(ifNull(alteration_value, ''), 2)) + exp(-10),
        toFloat64OrNull(ifNull(alteration_value, ''))
    ) AS alteration_value_num,
    toUInt8(alteration_value IS NULL OR alteration_value = '' OR upperUTF8(alteration_value) IN ('NA', 'NAN', 'N/A')) AS is_na
FROM genetic_alteration_derived;

EXCHANGE TABLES genetic_alteration_derived AND genetic_alteration_derived_v330;
DROP TABLE IF EXISTS genetic_alteration_derived_v330;

-- 7. Convert repetitive string columns on generic_assay_data_derived to LowCardinality(String)
DROP TABLE IF EXISTS generic_assay_data_derived_v330;
CREATE TABLE generic_assay_data_derived_v330 (
    sample_unique_id String,
    patient_unique_id String,
    genetic_entity_id String,
    value String,
    generic_assay_type LowCardinality(String),
    profile_stable_id LowCardinality(String),
    entity_stable_id LowCardinality(String),
    datatype LowCardinality(String),
    patient_level NUMERIC,
    profile_type LowCardinality(String)
) ENGINE = MergeTree()
ORDER BY (profile_type, entity_stable_id, patient_unique_id, sample_unique_id);

INSERT INTO generic_assay_data_derived_v330
SELECT
    sample_unique_id,
    patient_unique_id,
    genetic_entity_id,
    value,
    generic_assay_type,
    profile_stable_id,
    entity_stable_id,
    datatype,
    patient_level,
    profile_type
FROM generic_assay_data_derived;

EXCHANGE TABLES generic_assay_data_derived AND generic_assay_data_derived_v330;
DROP TABLE IF EXISTS generic_assay_data_derived_v330;

-- 8. Apply LowCardinality and Delta/ZSTD codecs in-place on mutation_derived and base annotation_json columns
ALTER TABLE mutation_derived
    MODIFY COLUMN molecularProfileId LowCardinality(String),
    MODIFY COLUMN studyId LowCardinality(String),
    MODIFY COLUMN mutationStatus LowCardinality(Nullable(String)),
    MODIFY COLUMN validationStatus LowCardinality(Nullable(String)),
    MODIFY COLUMN chr LowCardinality(Nullable(String)),
    MODIFY COLUMN startPosition Nullable(Int64) CODEC(Delta, ZSTD),
    MODIFY COLUMN endPosition Nullable(Int64) CODEC(Delta, ZSTD),
    MODIFY COLUMN mutationType LowCardinality(Nullable(String)),
    MODIFY COLUMN ncbiBuild LowCardinality(Nullable(String)),
    MODIFY COLUMN variantType LowCardinality(Nullable(String)),
    MODIFY COLUMN annotationJSON Nullable(String) CODEC(ZSTD),
    MODIFY COLUMN driverFilter LowCardinality(Nullable(String)),
    MODIFY COLUMN driverTiersFilter LowCardinality(Nullable(String)),
    MODIFY COLUMN `GENE.hugoGeneSymbol` LowCardinality(Nullable(String)),
    MODIFY COLUMN `GENE.type` LowCardinality(Nullable(String));

ALTER TABLE mutation MODIFY COLUMN `annotation_json` Nullable(String) CODEC(ZSTD);
ALTER TABLE sample_cna_event MODIFY COLUMN `annotation_json` Nullable(String) CODEC(ZSTD);
ALTER TABLE structural_variant MODIFY COLUMN `annotation_json` Nullable(String) CODEC(ZSTD);
