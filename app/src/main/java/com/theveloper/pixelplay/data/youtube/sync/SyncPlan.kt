package com.theveloper.pixelplay.data.youtube.sync

/** What to change on each side so that a list holds the same videos here and on YouTube. */
internal data class SyncPlan(
    val addHere: Set<String> = emptySet(),
    val removeHere: Set<String> = emptySet(),
    val addThere: Set<String> = emptySet(),
    val removeThere: Set<String> = emptySet(),
) {
    companion object {
        private const val MANY = 25

        /**
         * [known] is what both sides held after the last sync, which tells an added song from a
         * removed one. Null means a first sync: everything is kept, on both sides.
         *
         * When half of a long list seems to be gone, a failed read or an emptied database is more
         * likely than someone removing it all, so those songs are put back instead.
         */
        fun of(known: Set<String>?, here: Set<String>, there: Set<String>, thereIsComplete: Boolean): SyncPlan {
            val onlyThere = there - here
            val onlyHere = here - there
            if (known == null) {
                return SyncPlan(addHere = onlyThere, addThere = if (thereIsComplete) onlyHere else emptySet())
            }
            var removedHere = onlyThere.filterTo(HashSet()) { it in known }
            if (tooMany(removedHere, known)) removedHere = HashSet()
            var removedThere = onlyHere.filterTo(HashSet()) { it in known }
            if (there.isEmpty() || tooMany(removedThere, known)) removedThere = HashSet()
            return SyncPlan(
                addHere = onlyThere - removedHere,
                removeHere = if (thereIsComplete) removedThere else emptySet(),
                addThere = if (thereIsComplete) onlyHere - removedThere else emptySet(),
                removeThere = removedHere,
            )
        }

        private fun tooMany(removed: Set<String>, known: Set<String>) =
            removed.size > MANY && removed.size * 2 > known.size
    }
}
