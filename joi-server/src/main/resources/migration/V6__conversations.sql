-- The conversations of a character that has several (joi-core: Conversation). Joi has one for each assistant, which needs no row: its messages and
-- summaries have no conversation. The indexes begin with the conversation, since every question about messages and summaries names one.
CREATE TABLE conversations
(
    id              bigint      not null primary key,
    creation        timestamp,
    is_deleted      boolean     not null,
    modification    timestamp,
    uuid            varchar(36) not null unique,
    extendedContent blob,
    _fulltext       clob,
    userId          bigint,
    joi_id          bigint      not null REFERENCES assistants (id),
    kind            varchar(32) not null
);

CREATE TABLE conversations_SEQ
(
    next_val bigint
);
INSERT INTO conversations_SEQ (next_val) VALUES (1);

CREATE INDEX ix_conversations_joi ON conversations (joi_id, is_deleted);
CREATE INDEX ix_conversations_user ON conversations (userId, is_deleted);

ALTER TABLE chat_messages ADD COLUMN conversation_id bigint REFERENCES conversations (id);
ALTER TABLE summaries ADD COLUMN conversation_id bigint REFERENCES conversations (id);

DROP INDEX ix_chat_messages_joi;
CREATE INDEX ix_chat_messages_joi ON chat_messages (joi_id, conversation_id, is_deleted, sentAt);
DROP INDEX ix_summaries_joi;
CREATE INDEX ix_summaries_joi ON summaries (joi_id, conversation_id, is_deleted, coverFrom, coverTo);
