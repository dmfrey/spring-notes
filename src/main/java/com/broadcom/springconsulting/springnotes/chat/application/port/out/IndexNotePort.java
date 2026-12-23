package com.broadcom.springconsulting.springnotes.chat.application.port.out;

import java.util.UUID;

public interface IndexNotePort {

    // An idempotent upsert keyed by note id: indexing the same note again replaces its entry.
    void index( UUID noteId, String owner, String title, String content );

}
