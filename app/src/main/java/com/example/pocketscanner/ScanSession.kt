package com.example.pocketscanner

/**
 * Tracks the pages added during the current capture/import session, so that discarding the
 * Review screen removes exactly those pages (and nothing the document already had).
 */
class ScanSession {
    val addedPageIds = LinkedHashSet<String>()

    fun reset() = addedPageIds.clear()
    fun added(id: String) { addedPageIds.add(id) }
}
