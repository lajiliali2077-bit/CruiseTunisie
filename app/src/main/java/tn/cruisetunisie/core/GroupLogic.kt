package tn.cruisetunisie.core

import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlin.random.Random

/**
 * Business rules of cruise groups (SPEC §5.2), in plain Kotlin so they are tested on the JVM:
 * invite codes, search and sort of the discovery list, member order, and who may remove / leave.
 * firestore.rules enforces the same permissions on the server.
 */
object GroupLogic {

    /** No 0/O and 1/I/L look-alikes: a code read aloud or copied by hand stays unambiguous. */
    const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val CODE_LENGTH = 6

    private val DIACRITICS = "\\p{InCombiningDiacriticalMarks}+".toRegex()
    private val SPACES = "\\s+".toRegex()

    fun newInviteCode(random: Random = Random.Default): String =
        buildString(CODE_LENGTH) {
            repeat(CODE_LENGTH) { append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]) }
        }

    /** " ab c 12x " -> "ABC12X": what the user typed, ready to compare with stored codes. */
    fun normalizeCode(input: String): String = input.trim().replace(SPACES, "").uppercase(Locale.ROOT)

    fun isValidCode(code: String): Boolean =
        code.length == CODE_LENGTH && code.all { it in CODE_ALPHABET }

    /** Name or description contains [query], ignoring case and accents. A blank query keeps everything. */
    fun search(groups: List<GroupEntity>, query: String): List<GroupEntity> {
        val needle = fold(query.trim())
        if (needle.isEmpty()) return groups
        return groups.filter { fold(it.name).contains(needle) || fold(it.description).contains(needle) }
    }

    /** Biggest groups first, then by name in French alphabetical order. */
    fun sortForDiscovery(groups: List<GroupEntity>): List<GroupEntity> {
        val collator = frenchCollator()
        return groups.sortedWith(
            compareByDescending<GroupEntity> { it.memberCount }
                .thenComparator { a, b -> collator.compare(a.name, b.name) },
        )
    }

    /** Owner, then moderators, then members; same role: by name in French alphabetical order. */
    fun sortMembers(members: List<GroupMemberEntity>): List<GroupMemberEntity> {
        val collator = frenchCollator()
        return members.sortedWith(
            compareBy<GroupMemberEntity> { it.role.ordinal }
                .thenComparator { a, b -> collator.compare(a.displayName, b.displayName) },
        )
    }

    /** The owner removes anyone but himself; a moderator removes plain members only. */
    fun canRemove(actor: GroupRole?, target: GroupRole): Boolean = when (actor) {
        GroupRole.OWNER -> target != GroupRole.OWNER
        GroupRole.MODERATOR -> target == GroupRole.MEMBER
        else -> false
    }

    /** The owner cannot leave (the group would have no owner); a non-member has nothing to leave. */
    fun canLeave(role: GroupRole?): Boolean = role == GroupRole.MODERATOR || role == GroupRole.MEMBER

    private fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(DIACRITICS, "").lowercase(Locale.ROOT)

    private fun frenchCollator(): Collator =
        Collator.getInstance(Locale.FRANCE).apply { strength = Collator.PRIMARY }
}
