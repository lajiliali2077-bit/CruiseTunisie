package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.GroupEntity

/**
 * Who may read my live position (SPEC §5.4): my accepted friends plus the co-members of my groups.
 * The result is written in locations/{uid}.audience; firestore.rules only lets a uid read the document
 * when it is in that list. Plain Kotlin so it is tested on the JVM.
 */
object LocationAudience {

    /**
     * Union of [acceptedFriendUids] and the memberIds of the groups I belong to, without me, without
     * blanks, distinct and sorted (stable list: no useless rewrite when nothing changed).
     * A group of [myGroups] that does not contain [myUid] (e.g. a public group only cached for discovery)
     * adds nobody.
     */
    fun compute(
        myUid: String,
        acceptedFriendUids: Collection<String>,
        myGroups: Collection<GroupEntity>,
    ): List<String> {
        val coMembers = myGroups.filter { myUid in it.memberIds }.flatMap { it.memberIds }
        return (acceptedFriendUids + coMembers)
            .filter { it.isNotBlank() && it != myUid }
            .distinct()
            .sorted()
    }
}
