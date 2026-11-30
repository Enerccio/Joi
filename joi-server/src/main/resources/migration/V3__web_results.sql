-- WebResult: what her searches, pages and tasks brought back from the web. A table of its own, not extended attributes: the cache
-- looks a result up by assistant, kind, key and time (a search or page fetched again only when the kept one is older than the
-- user's minutes), and she reads one again by its id. The text and the label are in extendedContent. New, so no data to move.
CREATE TABLE web_results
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
    kind            varchar(16) not null,
    cache_key       varchar(64)
);

CREATE TABLE web_results_SEQ
(
    next_val bigint
);
INSERT INTO web_results_SEQ (next_val) VALUES (1);

CREATE INDEX ix_web_results_lookup ON web_results (joi_id, kind, cache_key, creation);
CREATE INDEX ix_web_results_joi ON web_results (joi_id, is_deleted, creation);
CREATE INDEX ix_web_results_user ON web_results (userId, is_deleted);
