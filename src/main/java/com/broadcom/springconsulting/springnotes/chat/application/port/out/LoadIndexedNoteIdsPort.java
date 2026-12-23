package com.broadcom.springconsulting.springnotes.chat.application.port.out;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

public interface LoadIndexedNoteIdsPort {

    // Which of the given note ids already have an index entry.
    Set<UUID> loadIndexedIds( Collection<UUID> noteIds );

}
