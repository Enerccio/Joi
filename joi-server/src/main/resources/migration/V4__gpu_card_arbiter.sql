-- The platform's card arbiter of a GPU (llm-vaadin-commons 1.1.0, gpu-control's /gpu/lease): the programs that share a card
-- (Joi, Marginalia) take turns through it. Columns of the platform's own entities (Gpu, GpuLock), so they are real columns as
-- the platform maps them, not extended attributes. The token is encrypted with the key of the installation. A lock says what
-- the card must hold for it: models of the llama-server routers and containers. All nullable: an existing GPU has no arbiter.
ALTER TABLE gpus ADD COLUMN arbiter_url varchar(2000);
ALTER TABLE gpus ADD COLUMN arbiter_token clob;
ALTER TABLE gpu_locks ADD COLUMN card_models varchar(2000);
ALTER TABLE gpu_locks ADD COLUMN card_containers varchar(2000);
