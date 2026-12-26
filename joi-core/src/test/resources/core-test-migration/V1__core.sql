-- The database of joi-core's tests: the tables of the platform and the core as Joi's migrations (joi-server) leave them. Written by
-- CoreSchemaTest of joi-server (-Djoi.core-schema.write=true), which also fails when it differs from Joi's. Only new databases
-- are made of it, so it is written again after a migration of Joi and never gets a second version.

CREATE TABLE users
(
    id           bigint      not null
        primary key,
    creation     timestamp,
    is_deleted   boolean     not null,
    modification timestamp,
    uuid         varchar(36) not null
        unique,
    fullName     clob,
    isAdmin      boolean     not null,
    login        varchar(64)
        unique,
    passwordHash clob,
    savedLogins  clob
, failedLogins int NOT NULL DEFAULT 0, lockedUntil bigint NOT NULL DEFAULT 0);

CREATE TABLE resources
(
    id           bigint      not null
        primary key,
    creation     timestamp,
    is_deleted   boolean     not null,
    modification timestamp,
    uuid         varchar(36) not null
        unique,
    hash         clob,
    mimeType     varchar(255),
    originalName clob,
    path         varchar(255),
    size         bigint      not null,
    userId       bigint
, objectId BIGINT, clazz VARCHAR(255), extendedContent blob, _fulltext clob);

CREATE TABLE settings
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    DTYPE           varchar(255),
    key             varchar(64),
    userId          bigint
, _fulltext clob);

CREATE TABLE ais
(
    id                  bigint      not null
        primary key,
    creation            timestamp,
    is_deleted          boolean     not null,
    modification        timestamp,
    uuid                varchar(36) not null
        unique,
    extendedContent     blob,
    ai_type             tinyint,
    enabledReasoning    boolean,
    jailbreak           clob,
    maxCompletionTokens integer,
    maxContext          integer,
    name                clob,
    needsJailbreak      boolean,
    reasoningEffort     varchar(255),
    userId              bigint
, _fulltext clob, shared boolean not null default false);

CREATE TABLE ais_openaicompat
(
    apiKey    clob,
    model     clob,
    modelName clob,
    uri       clob,
    id        bigint not null
        primary key
);

CREATE TABLE ais_extension
(
    extensionId varchar(255) not null,
    id          bigint       not null
        primary key
);

CREATE TABLE "protocols"
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    maxTokens       integer,
    name            clob,
    protocolType    tinyint,
    replyTokens     integer,
    userId          bigint
, _fulltext clob, shared boolean not null default false);

CREATE TABLE protocols_chatcompletion
(
    id bigint not null
        primary key
);

CREATE TABLE tags
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    value           varchar(255),
    userId          bigint
, _fulltext clob);

CREATE TABLE t2e
(
    id              bigint      not null
        primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null
        unique,
    extendedContent blob,
    clazz           varchar(255),
    negative        boolean,
    objectId        bigint,
    userId          bigint,
    tag_id          bigint
, _fulltext clob);

CREATE TABLE "usages"
(
    id                    bigint      not null primary key,
    creation              timestamp,
    is_deleted            boolean     not null,
    modification          timestamp,
    uuid                  varchar(36) not null unique,
    userId                bigint,
    ai_id                 bigint,
    prefillTokens         bigint      not null default 0,
    generatedTokens       bigint      not null default 0,
    requests              bigint      not null default 0,
    lastUsed              timestamp,
    periodPrefillTokens   bigint      not null default 0,
    periodGeneratedTokens bigint      not null default 0
);

CREATE TABLE jobs
(
    id           bigint       not null primary key,
    creation     timestamp,
    is_deleted   boolean      not null,
    modification timestamp,
    uuid         varchar(36)  not null unique,
    userId       bigint,
    ownerLogin   varchar(255),
    kind         varchar(64)  not null,
    label        varchar(255),
    status       varchar(16)  not null,
    startedAt    timestamp    not null,
    endedAt      timestamp,
    callCount    integer      not null default 0,
    failedCalls  integer      not null default 0
);

CREATE TABLE job_calls
(
    id           bigint       not null primary key,
    creation     timestamp,
    is_deleted   boolean      not null,
    modification timestamp,
    uuid         varchar(36)  not null unique,
    job_id       bigint       not null REFERENCES jobs (id),
    callType     varchar(16)  not null,
    backend      varchar(255),
    model        varchar(255),
    status       varchar(16)  not null,
    startedAt    timestamp    not null,
    endedAt      timestamp,
    error        varchar(1000)
);

CREATE TABLE gpus
(
    id           bigint       not null primary key,
    creation     timestamp,
    is_deleted   boolean      not null,
    modification timestamp,
    uuid         varchar(36)  not null unique,
    name         varchar(255) not null
, used_outside boolean not null default 0, arbiter_url varchar(2000), arbiter_token clob);

CREATE TABLE gpu_steps
(
    id             bigint        not null primary key,
    creation       timestamp,
    is_deleted     boolean       not null,
    modification   timestamp,
    uuid           varchar(36)   not null unique,
    name           varchar(255)  not null,
    url            varchar(2000) not null,
    method         varchar(16)   not null,
    headers        clob,
    body           clob,
    timeoutSeconds integer       not null default 0,
    waitSeconds    integer       not null default 0
);

CREATE TABLE gpu_locks
(
    id            bigint       not null primary key,
    creation      timestamp,
    is_deleted    boolean      not null,
    modification  timestamp,
    uuid          varchar(36)  not null unique,
    name          varchar(255) not null,
    gpu_id        bigint       not null REFERENCES gpus (id),
    maxConcurrent integer      not null default 0
, card_models varchar(2000), card_containers varchar(2000));

CREATE TABLE gpu_lock_acquire_steps
(
    lock_id  bigint  not null REFERENCES gpu_locks (id),
    step_id  bigint  not null REFERENCES gpu_steps (id),
    ordinal  integer not null,
    primary key (lock_id, ordinal)
);

CREATE TABLE gpu_lock_release_steps
(
    lock_id  bigint  not null REFERENCES gpu_locks (id),
    step_id  bigint  not null REFERENCES gpu_steps (id),
    ordinal  integer not null,
    primary key (lock_id, ordinal)
);

CREATE TABLE gpu_lock_always_steps
(
    lock_id  bigint  not null REFERENCES gpu_locks (id),
    step_id  bigint  not null REFERENCES gpu_steps (id),
    ordinal  integer not null,
    primary key (lock_id, ordinal)
);

CREATE TABLE permissions
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    permissionType  varchar(64) not null,
    holder_id       bigint,
    granted         boolean     not null default false
);

CREATE TABLE api_keys
(
    id              bigint       not null primary key,
    creation        timestamp,
    is_deleted      boolean      not null,
    modification    timestamp,
    uuid            varchar(36)  not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    name            varchar(255) not null,
    keyPrefix       varchar(32)  not null unique,
    secretHash      varchar(64)  not null
);

CREATE TABLE users_SEQ
(
    next_val bigint
);
INSERT INTO users_SEQ (next_val) VALUES (1);

CREATE TABLE resources_SEQ
(
    next_val bigint
);
INSERT INTO resources_SEQ (next_val) VALUES (1);

CREATE TABLE settings_SEQ
(
    next_val bigint
);
INSERT INTO settings_SEQ (next_val) VALUES (1);

CREATE TABLE ais_SEQ
(
    next_val bigint
);
INSERT INTO ais_SEQ (next_val) VALUES (1);

CREATE TABLE protocols_SEQ
(
    next_val bigint
);
INSERT INTO protocols_SEQ (next_val) VALUES (1);

CREATE TABLE tags_SEQ
(
    next_val bigint
);
INSERT INTO tags_SEQ (next_val) VALUES (1);

CREATE TABLE t2e_SEQ
(
    next_val bigint
);
INSERT INTO t2e_SEQ (next_val) VALUES (1);

CREATE TABLE usages_SEQ
(
    next_val bigint
);
INSERT INTO usages_SEQ (next_val) VALUES (1);

CREATE TABLE jobs_SEQ
(
    next_val bigint
);
INSERT INTO jobs_SEQ (next_val) VALUES (1);

CREATE TABLE job_calls_SEQ
(
    next_val bigint
);
INSERT INTO job_calls_SEQ (next_val) VALUES (1);

CREATE TABLE gpus_SEQ
(
    next_val bigint
);
INSERT INTO gpus_SEQ (next_val) VALUES (1);

CREATE TABLE gpu_steps_SEQ
(
    next_val bigint
);
INSERT INTO gpu_steps_SEQ (next_val) VALUES (1);

CREATE TABLE gpu_locks_SEQ
(
    next_val bigint
);
INSERT INTO gpu_locks_SEQ (next_val) VALUES (1);

CREATE TABLE permissions_SEQ
(
    next_val bigint
);
INSERT INTO permissions_SEQ (next_val) VALUES (1);

CREATE TABLE api_keys_SEQ
(
    next_val bigint
);
INSERT INTO api_keys_SEQ (next_val) VALUES (1);

CREATE TABLE assistants
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint
);

CREATE TABLE chat_messages
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    joi_id          bigint               REFERENCES assistants (id),
    type            varchar(16) not null,
    sentAt          timestamp   not null,
    pinned          boolean     not null default 0,
    privateMode     boolean     not null default 0
);

CREATE TABLE message_prompts
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    message_id      bigint      REFERENCES chat_messages (id),
    builtPrompt     blob
);

CREATE TABLE summaries
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    joi_id          bigint               REFERENCES assistants (id),
    summaryType     varchar(16) not null,
    coverFrom       timestamp   not null,
    coverTo         timestamp   not null,
    privateMode     boolean     not null default 0
);

CREATE TABLE memories
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    joi_id            bigint               REFERENCES assistants (id),
    importance        varchar(16) not null,
    privateMode       boolean     not null default 0,
    source_message_id bigint      REFERENCES chat_messages (id)
);

CREATE TABLE models
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    resource_id     bigint      REFERENCES resources (id)
);

CREATE TABLE bodies
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    joi_id          bigint               REFERENCES assistants (id),
    model_id        bigint      REFERENCES models (id),
    lkg_model_id    bigint      REFERENCES models (id),
    active          boolean     not null default 0
);

CREATE TABLE animation_packs
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint
);

CREATE TABLE animations
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    resource_id     bigint      REFERENCES resources (id)
);

CREATE TABLE assistants_SEQ
(
    next_val bigint
);
INSERT INTO assistants_SEQ (next_val) VALUES (1);

CREATE TABLE chat_messages_SEQ
(
    next_val bigint
);
INSERT INTO chat_messages_SEQ (next_val) VALUES (1);

CREATE TABLE message_prompts_SEQ
(
    next_val bigint
);
INSERT INTO message_prompts_SEQ (next_val) VALUES (1);

CREATE TABLE summaries_SEQ
(
    next_val bigint
);
INSERT INTO summaries_SEQ (next_val) VALUES (1);

CREATE TABLE memories_SEQ
(
    next_val bigint
);
INSERT INTO memories_SEQ (next_val) VALUES (1);

CREATE TABLE models_SEQ
(
    next_val bigint
);
INSERT INTO models_SEQ (next_val) VALUES (1);

CREATE TABLE animation_packs_SEQ
(
    next_val bigint
);
INSERT INTO animation_packs_SEQ (next_val) VALUES (1);

CREATE TABLE animations_SEQ
(
    next_val bigint
);
INSERT INTO animations_SEQ (next_val) VALUES (1);

CREATE TABLE bodies_SEQ
(
    next_val bigint
);
INSERT INTO bodies_SEQ (next_val) VALUES (1);

CREATE INDEX user_is_deleted_idx
    on users (is_deleted);

CREATE INDEX ix_resources_object ON resources (clazz, objectId);

CREATE INDEX ix_resources_user_hash ON resources (userId, hash);

CREATE INDEX ix_resources_user_list ON resources (userId, is_deleted, creation);

CREATE INDEX resource_is_deleted_ix
    on resources (is_deleted);

CREATE INDEX ix_settings_key_user ON settings (key, userId);

CREATE INDEX ai_is_deleted_idx
    on ais (is_deleted);

CREATE INDEX ai_type_idx
    on ais (ai_type);

CREATE INDEX ix_ais_shared ON ais (shared, is_deleted);

CREATE INDEX ix_ais_user ON ais (userId, is_deleted);

CREATE INDEX ix_protocols_shared ON protocols (shared, is_deleted);

CREATE INDEX ix_protocols_user ON protocols (userId, is_deleted);

CREATE INDEX protocol_is_deleted_idx ON protocols (is_deleted);

CREATE INDEX ix_tags_user ON tags (userId, is_deleted);

CREATE INDEX ix_t2e_object ON t2e (objectId, clazz, negative);

CREATE INDEX ix_t2e_tag ON t2e (tag_id, clazz, negative);

CREATE INDEX ix_usages_user ON usages (userId, is_deleted);

CREATE UNIQUE INDEX ux_usages_ai_user ON usages (ai_id, userId);

CREATE INDEX ix_jobs_started ON jobs (startedAt);

CREATE INDEX ix_jobs_user ON jobs (userId, startedAt);

CREATE INDEX ix_job_calls_job ON job_calls (job_id, startedAt);

CREATE INDEX ix_gpu_locks_gpu ON gpu_locks (gpu_id);

CREATE INDEX ix_permissions_holder ON permissions (holder_id, permissionType, is_deleted);

CREATE INDEX ix_api_keys_owner ON api_keys (userId, is_deleted);

CREATE INDEX ix_models_user ON models (userId, is_deleted);

CREATE INDEX ix_bodies_joi ON bodies (joi_id, is_deleted);

CREATE INDEX ix_animation_packs_user ON animation_packs (userId, is_deleted);

CREATE INDEX ix_animations_user ON animations (userId, is_deleted);

CREATE INDEX ix_bodies_user ON bodies (userId, is_deleted);

CREATE INDEX ix_assistants_user ON assistants (userId, is_deleted);

CREATE INDEX ix_chat_messages_joi ON chat_messages (joi_id, is_deleted, sentAt);

CREATE INDEX ix_chat_messages_user ON chat_messages (userId, is_deleted);

CREATE INDEX ix_message_prompts_message ON message_prompts (message_id, is_deleted);

CREATE INDEX ix_message_prompts_user ON message_prompts (userId, is_deleted);

CREATE INDEX ix_summaries_joi ON summaries (joi_id, is_deleted, coverFrom, coverTo);

CREATE INDEX ix_summaries_user ON summaries (userId, is_deleted);

CREATE INDEX ix_memories_joi ON memories (joi_id, is_deleted, importance);

CREATE INDEX ix_memories_user ON memories (userId, is_deleted);
