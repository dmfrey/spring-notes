package com.broadcom.springconsulting.springnotes.notes.application.domain.model;

import org.springframework.modulith.NamedInterface;

@NamedInterface( "events" )
public enum ChecklistAction {
    ITEM_ADDED,
    ITEM_REMOVED,
    ITEM_TOGGLED,
    ITEMS_REORDERED
}
