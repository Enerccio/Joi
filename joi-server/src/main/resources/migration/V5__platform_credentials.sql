-- The credentials of the API are the platform's (llm-vaadin-commons 1.1.0): tokens, OAuth devices and local clients are rows of
-- api_keys (their kind, client and partner are extended attributes). Joi's own table of them goes: the devices pair again and
-- the users make their tokens again.
DROP INDEX IF EXISTS ix_access_tokens_user;
DROP TABLE IF EXISTS access_tokens_SEQ;
DROP TABLE IF EXISTS access_tokens;
