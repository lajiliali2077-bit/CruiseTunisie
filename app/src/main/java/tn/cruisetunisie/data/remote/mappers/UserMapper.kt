package tn.cruisetunisie.data.remote.mappers

import com.google.firebase.firestore.DocumentSnapshot
import tn.cruisetunisie.data.local.entities.Role
import tn.cruisetunisie.data.local.entities.UserEntity

/** Full users/{uid} document (SPEC §4). groupIds is managed separately (joins/leaves). */
fun UserEntity.toMap(): Map<String, Any?> = mapOf(
    "username" to username,
    "displayName" to displayName,
    "email" to email,
    "role" to role.name,
    "banned" to banned,
    "bio" to bio,
    "car" to carMap(),
    "avatarUrl" to avatarUrl,
    "createdAt" to createdAt,
    "updatedAt" to updatedAt,
)

/** Only the fields a user may edit on their own profile (no role, banned, email, username, createdAt). */
fun UserEntity.toProfileUpdateMap(): Map<String, Any?> = mapOf(
    "displayName" to displayName,
    "bio" to bio,
    "car" to carMap(),
    "avatarUrl" to avatarUrl,
    "updatedAt" to updatedAt,
)

private fun UserEntity.carMap(): Map<String, Any?>? =
    if (carBrand == null && carModel == null && carYear == null && carColor == null && carPhotoUrl == null) null
    else mapOf(
        "brand" to carBrand,
        "model" to carModel,
        "year" to carYear?.toLong(),
        "color" to carColor,
        "photoUrl" to carPhotoUrl,
    )

fun DocumentSnapshot.toUserEntity(): UserEntity? {
    if (!exists()) return null
    val car = get("car") as? Map<*, *>
    return UserEntity(
        uid = id,
        username = getString("username") ?: return null,
        displayName = getString("displayName") ?: getString("username").orEmpty(),
        email = getString("email").orEmpty(),
        role = Role.entries.firstOrNull { it.name == getString("role") } ?: Role.MEMBER,
        banned = getBoolean("banned") ?: false,
        bio = getString("bio").orEmpty(),
        carBrand = car?.get("brand") as? String,
        carModel = car?.get("model") as? String,
        carYear = (car?.get("year") as? Number)?.toInt(),
        carColor = car?.get("color") as? String,
        carPhotoUrl = car?.get("photoUrl") as? String,
        avatarUrl = getString("avatarUrl"),
        createdAt = (get("createdAt") as? Number)?.toLong() ?: 0L,
        updatedAt = (get("updatedAt") as? Number)?.toLong() ?: 0L,
    )
}

/** Ids of the groups the user belongs to (users/{uid}.groupIds, not stored in UserEntity). */
fun DocumentSnapshot.groupIds(): List<String> =
    (get("groupIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
