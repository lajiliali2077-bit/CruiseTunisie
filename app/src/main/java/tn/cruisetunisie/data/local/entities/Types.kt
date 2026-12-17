package tn.cruisetunisie.data.local.entities

/** Global role of a user (SPEC §4: users.role). */
enum class Role { MEMBER, ADMIN }

/** Role of a member inside a group. */
enum class GroupRole { OWNER, MODERATOR, MEMBER }

/** State of a friendship request. */
enum class FriendStatus { PENDING, ACCEPTED }

/** SORTIE = road trip with a route; CAR_MEET = static meeting (no waypoints, no destination). */
enum class EventType { SORTIE, CAR_MEET }

/** PUBLIC = visible to everyone; GROUPS = only members of the listed groups. */
enum class Visibility { PUBLIC, GROUPS }

enum class EventStatus { PLANNED, ONGOING, DONE, CANCELLED }

enum class WaypointKind { REPOS, PHOTO, MEET }

enum class MediaType { IMAGE, VIDEO }

/** Kind of offline write waiting in the sync queue. */
enum class OpType { CREATE, UPDATE, DELETE }

/** A stop on a SORTIE route (stored as JSON inside EventEntity). */
data class Waypoint(
    val lat: Double,
    val lng: Double,
    val label: String,
    val kind: WaypointKind,
)
