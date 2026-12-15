-- H2 copy of the mosip_hotlist DDL (db_scripts/mosip_hotlist/ddl/hotlist-hotlist.sql, hotlist-hotlist_h.sql),
-- for the hotlist test contexts (jdbc:h2:mem:hotlist). Comments and grants left out; no schema change.
CREATE SCHEMA IF NOT EXISTS hotlist;

CREATE TABLE IF NOT EXISTS hotlist.hotlist (
	id_hash character varying(128) NOT NULL,
	id_value character varying NOT NULL,
	id_type character varying(128) NOT NULL,
	status character varying(64),
	start_timestamp timestamp,
	expiry_timestamp timestamp,
	cr_by character varying(256) NOT NULL,
	cr_dtimes timestamp NOT NULL,
	upd_by character varying(256),
	upd_dtimes timestamp,
	is_deleted boolean,
	del_dtimes timestamp,
	CONSTRAINT "pk_idHashidType" PRIMARY KEY (id_hash,id_type)
);

CREATE TABLE IF NOT EXISTS hotlist.hotlist_h (
	id_hash character varying(128) NOT NULL,
	id_value character varying NOT NULL,
	id_type character varying(128) NOT NULL,
	status character varying(64),
	start_timestamp timestamp NOT NULL,
	expiry_timestamp timestamp,
	cr_by character varying(256) NOT NULL,
	cr_dtimes timestamp NOT NULL,
	upd_by character varying(256),
	upd_dtimes timestamp,
	is_deleted boolean,
	del_dtimes timestamp,
	CONSTRAINT "pk_idHashidTypestarttimestamp" PRIMARY KEY (id_hash,id_type,start_timestamp)
);
