/**
 * Output adapter for chat's own table, {@code vector_store} (pgvector). It writes and deletes
 * index entries keyed by the note's id, so indexing is an idempotent upsert, and never reads any
 * other module's tables.
 */
package com.broadcom.springconsulting.springnotes.chat.adapter.out.persistence;
