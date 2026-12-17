package tn.cruisetunisie.data.seed

import java.util.Calendar
import java.util.TimeZone
import tn.cruisetunisie.core.LatLng
import tn.cruisetunisie.core.PolylineCodec
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.EventType
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.data.local.entities.FriendStatus
import tn.cruisetunisie.data.local.entities.FriendshipEntity
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.GroupRole
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.UserEntity
import tn.cruisetunisie.data.local.entities.Visibility
import tn.cruisetunisie.data.local.entities.Waypoint
import tn.cruisetunisie.data.local.entities.WaypointKind

/**
 * Demo content (SPEC §5.10). This is DATA, not UI: the French texts below are the content of fictional users,
 * groups, events and posts, like rows of a database, so they live here and not in strings.xml.
 * Every id starts with "demo_" (fixed ids = idempotent seeding; the security rules recognise them).
 * Pure Kotlin (no Android class): dates are computed from [now] so the events always lie in the future.
 */
object DemoData {

    const val PREFIX = "demo_"

    const val FRIEND_1 = "demo_friend_1"
    const val FRIEND_2 = "demo_friend_2"
    const val FRIEND_3 = "demo_friend_3"
    const val FRIEND_4 = "demo_friend_4"

    const val GROUP_NIGHT = "demo_group_1"
    const val GROUP_SAHEL = "demo_group_2"
    const val GROUP_JDM = "demo_group_3"

    /** The demo friends that become accepted friends of the logged-in demo account. */
    val FRIENDS_OF_CURRENT_USER = listOf(FRIEND_1, FRIEND_2, FRIEND_3)

    /** Groups the logged-in demo account joins (2 public + the private one). */
    val GROUPS_TO_JOIN = listOf(GROUP_NIGHT, GROUP_SAHEL, GROUP_JDM)

    private val TUNIS: TimeZone = TimeZone.getTimeZone("Africa/Tunis")
    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR

    fun isDemoId(id: String): Boolean = id.startsWith(PREFIX)

    // ---------------------------------------------------------------- friends + positions

    private data class Friend(
        val uid: String,
        val username: String,
        val displayName: String,
        val bio: String,
        val brand: String,
        val model: String,
        val year: Int,
        val color: String,
        val lat: Double,
        val lng: Double,
        val minutesAgo: Int,
        val speedKmh: Double?,
    )

    private val FRIENDS = listOf(
        Friend(
            FRIEND_1, "yassine.gti", "Yassine Trabelsi",
            "Golf 7 GTI, sorties de nuit et café à La Marsa le week-end.",
            "Volkswagen", "Golf 7 GTI", 2016, "Rouge tornade",
            36.8782, 10.3247, 3, null,
        ),
        Friend(
            FRIEND_2, "amira_rs", "Amira Ben Salah",
            "Clio RS Trophy, fan de routes côtières et de photos au coucher du soleil.",
            "Renault", "Clio RS", 2015, "Jaune Sirius",
            36.8456, 10.2780, 7, 42.0,
        ),
        Friend(
            FRIEND_3, "karim.m3", "Karim Mejri",
            "Propriétaire d'une E46 depuis dix ans. Toujours partant pour la mécanique.",
            "BMW", "M3 E46", 2004, "Gris Silverstone",
            36.8590, 10.1640, 12, null,
        ),
        Friend(
            FRIEND_4, "nour.jdm", "Nour Haddad",
            "Culture JDM, drift et meets du vendredi soir.",
            "Nissan", "Silvia S15", 2001, "Blanc perle",
            36.8528, 10.3233, 25, 18.0,
        ),
    )

    private fun nameOf(uid: String): String = FRIENDS.firstOrNull { it.uid == uid }?.displayName ?: uid

    fun friendUsers(now: Long): List<UserEntity> = FRIENDS.mapIndexed { i, f ->
        val created = now - (120L - i * 15L) * DAY
        UserEntity(
            uid = f.uid,
            username = f.username,
            displayName = f.displayName,
            email = "${f.username.replace('.', '_')}@demo.cruisetunisie.tn",
            bio = f.bio,
            carBrand = f.brand,
            carModel = f.model,
            carYear = f.year,
            carColor = f.color,
            createdAt = created,
            updatedAt = created,
        )
    }

    fun friendLocations(now: Long): List<FriendLocationEntity> = FRIENDS.map { f ->
        FriendLocationEntity(
            uid = f.uid,
            displayName = f.displayName,
            lat = f.lat,
            lng = f.lng,
            speedKmh = f.speedKmh,
            updatedAt = now - f.minutesAgo * MINUTE,
        )
    }

    /** Accepted friendships between [uid] and demo_friend_1..3 (id = sorted uids joined by "_"). */
    fun friendshipsFor(uid: String, now: Long): List<FriendshipEntity> = FRIENDS_OF_CURRENT_USER.map { friend ->
        val (a, b) = if (uid <= friend) uid to friend else friend to uid
        FriendshipEntity(
            id = FriendshipEntity.idFor(uid, friend),
            userA = a,
            userB = b,
            requesterId = friend,
            status = FriendStatus.ACCEPTED,
            updatedAt = now,
        )
    }

    // ---------------------------------------------------------------- groups

    private val MEMBERSHIP: Map<String, List<Pair<String, GroupRole>>> = mapOf(
        GROUP_NIGHT to listOf(FRIEND_1 to GroupRole.OWNER, FRIEND_2 to GroupRole.MODERATOR, FRIEND_3 to GroupRole.MEMBER),
        GROUP_SAHEL to listOf(FRIEND_2 to GroupRole.OWNER, FRIEND_4 to GroupRole.MEMBER),
        GROUP_JDM to listOf(FRIEND_4 to GroupRole.OWNER, FRIEND_3 to GroupRole.MODERATOR),
    )

    /** Ids of the demo groups a demo friend belongs to (users/{uid}.groupIds). */
    fun groupIdsOf(uid: String): List<String> =
        MEMBERSHIP.filterValues { members -> members.any { it.first == uid } }.keys.toList()

    /** The demo groups with the demo friends only (the current user is added by the join step). */
    fun groups(now: Long): List<GroupEntity> = listOf(
        group(
            GROUP_NIGHT, "Night Cruisers Tunis",
            "Balades nocturnes dans le Grand Tunis : corniche de La Marsa, Gammarth et Sidi Bou Saïd. " +
                "Conduite calme, respect du code de la route et café à l'arrivée.",
            isPublic = true, code = "NCT216", now = now,
        ),
        group(
            GROUP_SAHEL, "Sahel Drivers",
            "Les passionnés de Sousse, Monastir et Mahdia. Sorties sur la côte, meets sur la corniche " +
                "et entraide mécanique.",
            isPublic = true, code = "SAHEL7", now = now,
        ),
        group(
            GROUP_JDM, "JDM Tunisie",
            "Groupe privé pour les propriétaires de voitures japonaises : Silvia, Skyline, Civic Type R, " +
                "Impreza… Accès sur code d'invitation.",
            isPublic = false, code = "JDM216", now = now,
        ),
    )

    private fun group(id: String, name: String, description: String, isPublic: Boolean, code: String, now: Long) =
        MEMBERSHIP.getValue(id).let { members ->
            GroupEntity(
                id = id,
                name = name,
                description = description,
                ownerId = members.first { it.second == GroupRole.OWNER }.first,
                isPublic = isPublic,
                inviteCode = code,
                memberIds = members.map { it.first },
                memberCount = members.size,
                updatedAt = now,
            )
        }

    fun groupMembers(now: Long): List<GroupMemberEntity> = MEMBERSHIP.flatMap { (gid, members) ->
        members.mapIndexed { i, (uid, role) ->
            val joined = now - (60L - i * 5L) * DAY
            GroupMemberEntity(gid, uid, role, nameOf(uid), joinedAt = joined, updatedAt = joined)
        }
    }

    fun messages(now: Long): List<MessageEntity> = listOf(
        message("demo_msg_1", GROUP_NIGHT, FRIEND_1, "Salut tout le monde ! Meet à Sidi Bou Saïd cette semaine, qui vient ?", now - 5 * HOUR),
        message("demo_msg_2", GROUP_NIGHT, FRIEND_2, "Présente ! Je ramène l'appareil photo pour les photos au coucher du soleil.", now - 4 * HOUR),
        message("demo_msg_3", GROUP_NIGHT, FRIEND_3, "Partant aussi. Rendez-vous au parking de la falaise vers 20 h ?", now - 3 * HOUR),
        message("demo_msg_4", GROUP_JDM, FRIEND_4, "Le parcours de Zaghouan est en ligne, pensez à faire le plein avant le départ.", now - 26 * HOUR),
    )

    private fun message(id: String, gid: String, sender: String, text: String, at: Long) =
        MessageEntity(id, gid, sender, nameOf(sender), text = text, createdAt = at, updatedAt = at)

    // ---------------------------------------------------------------- events

    fun events(now: Long): List<EventEntity> = listOf(
        // 1. CAR_MEET: no waypoints, no destination, no route.
        EventEntity(
            id = "demo_event_1",
            type = EventType.CAR_MEET,
            title = "Car meet au coucher du soleil à Sidi Bou Saïd",
            description = "Rassemblement au parking de la falaise, vue sur le golfe de Tunis. " +
                "Toutes les voitures sont les bienvenues. Pas de burn, pas de musique forte : on respecte le village.",
            organizerId = FRIEND_1,
            organizerName = nameOf(FRIEND_1),
            organizerPhone = "+216 22 418 305",
            visibility = Visibility.PUBLIC,
            startAt = at(now, daysAhead = 2, hour = 20, minute = 0),
            endAt = at(now, daysAhead = 2, hour = 23, minute = 0),
            meetingLat = 36.8705,
            meetingLng = 10.3476,
            meetingLabel = "Parking de la falaise, Sidi Bou Saïd",
            capacity = 40,
            participantIds = listOf(FRIEND_1, FRIEND_2, FRIEND_4),
            updatedAt = now,
        ),
        // 2. SORTIE Tunis -> Hammamet by the A1.
        sortie(
            id = "demo_event_2",
            title = "Sortie dominicale Tunis – Hammamet par l'A1",
            description = "Départ groupé de Ben Arous, autoroute A1 à allure régulière, pause à Grombalia " +
                "puis photos devant la médina de Hammamet. Arrivée à la marina de Yasmine pour le petit-déjeuner.",
            organizer = FRIEND_2,
            visibility = Visibility.PUBLIC,
            groupIds = emptyList(),
            startAt = nextSunday(now, minDays = 3, hour = 8, minute = 30),
            meeting = Stop(36.7530, 10.2280, "Station-service, entrée de l'A1 à Ben Arous"),
            route = listOf(
                LatLng(36.7530, 10.2280), LatLng(36.7105, 10.3420), LatLng(36.6620, 10.4210),
                LatLng(36.6000, 10.4900), LatLng(36.4900, 10.5600), LatLng(36.4250, 10.5900),
                LatLng(36.3990, 10.6150), LatLng(36.3700, 10.5480),
            ),
            waypoints = listOf(
                Waypoint(36.6000, 10.4900, "Aire de repos de Grombalia", WaypointKind.REPOS),
                Waypoint(36.3990, 10.6150, "Médina de Hammamet", WaypointKind.PHOTO),
            ),
            destination = Stop(36.3700, 10.5480, "Marina de Yasmine Hammamet"),
            distanceKm = 68.0,
            durationMin = 55,
            capacity = 25,
            participants = listOf(FRIEND_2, FRIEND_1),
            now = now,
        ),
        // 3. SORTIE mountain road Tabarka – Aïn Draham.
        sortie(
            id = "demo_event_3",
            title = "Routes de montagne : Aïn Draham et Tabarka",
            description = "Grande sortie vers le Nord-Ouest : forêts de chênes-lièges, virages d'Aïn Draham " +
                "et descente vers Tabarka. Départ tôt, prévoyez le plein et un pique-nique.",
            organizer = FRIEND_3,
            visibility = Visibility.GROUPS,
            groupIds = listOf(GROUP_NIGHT),
            startAt = nextSunday(now, minDays = 10, hour = 7, minute = 0),
            meeting = Stop(36.8080, 10.0970, "Station-service, sortie ouest de Tunis (La Manouba)"),
            route = listOf(
                LatLng(36.8080, 10.0970), LatLng(36.7450, 9.8100), LatLng(36.7000, 9.4500),
                LatLng(36.7256, 9.1817), LatLng(36.7500, 8.9500), LatLng(36.7790, 8.6870),
                LatLng(36.8700, 8.7200), LatLng(36.9590, 8.7570),
            ),
            waypoints = listOf(
                Waypoint(36.7256, 9.1817, "Pause café à Béja", WaypointKind.REPOS),
                Waypoint(36.7790, 8.6870, "Belvédère d'Aïn Draham", WaypointKind.PHOTO),
                Waypoint(36.8700, 8.7200, "Mini-meet à Babouch", WaypointKind.MEET),
            ),
            destination = Stop(36.9590, 8.7570, "Port de Tabarka"),
            distanceKm = 185.0,
            durationMin = 190,
            capacity = 15,
            participants = listOf(FRIEND_3, FRIEND_1),
            now = now,
        ),
        // 4. CAR_MEET at the old port of Bizerte.
        EventEntity(
            id = "demo_event_4",
            type = EventType.CAR_MEET,
            title = "Meet du vieux port de Bizerte",
            description = "Soirée détente sur les quais du vieux port. Exposition libre, discussions mécanique " +
                "et photos avec les lumières de la Kasbah.",
            organizerId = FRIEND_4,
            organizerName = nameOf(FRIEND_4),
            visibility = Visibility.PUBLIC,
            startAt = at(now, daysAhead = 6, hour = 19, minute = 30),
            meetingLat = 37.2747,
            meetingLng = 9.8710,
            meetingLabel = "Vieux port de Bizerte",
            capacity = 60,
            participantIds = listOf(FRIEND_4, FRIEND_3),
            updatedAt = now,
        ),
        // 5. SORTIE coastal Cap Bon to Kélibia.
        sortie(
            id = "demo_event_5",
            title = "Tour du Cap Bon jusqu'à Kélibia",
            description = "Route côtière par Nabeul, Korba et Menzel Temime. Arrêt photo au fort de Kélibia, " +
                "déjeuner poisson au port.",
            organizer = FRIEND_2,
            visibility = Visibility.GROUPS,
            groupIds = listOf(GROUP_SAHEL),
            startAt = nextSunday(now, minDays = 17, hour = 8, minute = 0),
            meeting = Stop(36.6960, 10.4900, "Station-service de Soliman"),
            route = listOf(
                LatLng(36.6960, 10.4900), LatLng(36.6000, 10.5000), LatLng(36.4561, 10.7376),
                LatLng(36.5786, 10.8586), LatLng(36.7800, 10.9900), LatLng(36.8510, 11.1080),
                LatLng(36.8420, 11.1090),
            ),
            waypoints = listOf(
                Waypoint(36.5786, 10.8586, "Corniche de Korba", WaypointKind.REPOS),
                Waypoint(36.8510, 11.1080, "Fort de Kélibia", WaypointKind.PHOTO),
            ),
            destination = Stop(36.8420, 11.1090, "Port de Kélibia"),
            distanceKm = 112.0,
            durationMin = 105,
            capacity = 20,
            participants = listOf(FRIEND_2, FRIEND_4),
            now = now,
        ),
        // 6. SORTIE to the Temple des Eaux of Zaghouan.
        sortie(
            id = "demo_event_6",
            title = "Matinée au Temple des Eaux de Zaghouan",
            description = "Départ de Radès, passage le long de l'aqueduc romain puis montée jusqu'au Temple des Eaux. " +
                "Rythme tranquille, idéal pour une première sortie.",
            organizer = FRIEND_4,
            visibility = Visibility.GROUPS,
            groupIds = listOf(GROUP_JDM),
            startAt = at(now, daysAhead = 12, hour = 9, minute = 0),
            meeting = Stop(36.7480, 10.2720, "Parking du stade de Radès"),
            route = listOf(
                LatLng(36.7480, 10.2720), LatLng(36.6810, 10.2880), LatLng(36.6830, 10.1530),
                LatLng(36.5600, 10.1500), LatLng(36.4500, 10.1450), LatLng(36.4029, 10.1429),
                LatLng(36.3956, 10.1386),
            ),
            waypoints = listOf(
                Waypoint(36.6830, 10.1530, "Arches de l'aqueduc romain", WaypointKind.PHOTO),
            ),
            destination = Stop(36.3956, 10.1386, "Temple des Eaux, Zaghouan"),
            distanceKm = 58.0,
            durationMin = 60,
            capacity = 15,
            participants = listOf(FRIEND_4, FRIEND_3),
            now = now,
        ),
    )

    private data class Stop(val lat: Double, val lng: Double, val label: String)

    private fun sortie(
        id: String,
        title: String,
        description: String,
        organizer: String,
        visibility: Visibility,
        groupIds: List<String>,
        startAt: Long,
        meeting: Stop,
        route: List<LatLng>,
        waypoints: List<Waypoint>,
        destination: Stop,
        distanceKm: Double,
        durationMin: Int,
        capacity: Int,
        participants: List<String>,
        now: Long,
    ) = EventEntity(
        id = id,
        type = EventType.SORTIE,
        title = title,
        description = description,
        organizerId = organizer,
        organizerName = nameOf(organizer),
        visibility = visibility,
        groupIds = groupIds,
        startAt = startAt,
        endAt = startAt + (durationMin + 120) * MINUTE,
        meetingLat = meeting.lat,
        meetingLng = meeting.lng,
        meetingLabel = meeting.label,
        waypoints = waypoints,
        destLat = destination.lat,
        destLng = destination.lng,
        destLabel = destination.label,
        routePolyline = PolylineCodec.encode(route),
        distanceKm = distanceKm,
        durationMin = durationMin,
        capacity = capacity,
        participantIds = participants,
        updatedAt = now,
    )

    // ---------------------------------------------------------------- forum

    fun posts(now: Long): List<PostEntity> = listOf(
        post(
            "demo_post_1", FRIEND_1,
            "Le meet de Sidi Bou Saïd est confirmé ! Rendez-vous au parking de la falaise, on se gare en épi " +
                "pour laisser passer les habitants. Venez nombreux.",
            listOf("#carmeet", "#annonce"), likes = 24, comments = 2, hoursAgo = 3, pinned = true, now = now,
        ),
        post(
            "demo_post_2", FRIEND_2,
            "Quelques photos de la Clio sur la corniche de Hammamet hier soir. La lumière était parfaite.",
            listOf("#photo"), likes = 41, comments = 1, hoursAgo = 9, now = now,
        ),
        post(
            "demo_post_3", FRIEND_3,
            "Bruit de claquement à froid sur l'E46, ça disparaît après cinq minutes. Poussoirs hydrauliques ? " +
                "Quelqu'un connaît un bon atelier BMW à Tunis ?",
            listOf("#mécanique"), likes = 6, comments = 0, hoursAgo = 20, now = now,
        ),
        post(
            "demo_post_4", FRIEND_4,
            "Sortie au Temple des Eaux de Zaghouan bientôt avec le groupe JDM. Rythme tranquille, idéal pour les nouveaux.",
            listOf("#sortie"), likes = 12, comments = 0, hoursAgo = 30, now = now,
        ),
        post(
            "demo_post_5", FRIEND_2,
            "Petit rappel avant les sorties : pression des pneus, niveau d'huile et liquide de refroidissement. " +
                "Cinq minutes de vérification évitent une panne sur l'autoroute.",
            listOf("#mécanique", "#sortie"), likes = 18, comments = 0, hoursAgo = 46, now = now,
        ),
        post(
            "demo_post_6", FRIEND_1,
            "Qui serait partant pour un tour du Cap Bon un dimanche matin ? Départ de Soliman, retour par Kélibia.",
            listOf("#sortie"), likes = 9, comments = 0, hoursAgo = 70, now = now,
        ),
        post(
            "demo_post_7", FRIEND_4,
            "La S15 est enfin de retour après trois mois d'attente pour les pièces. Elle sera au meet de Bizerte !",
            listOf("#carmeet", "#photo"), likes = 33, comments = 0, hoursAgo = 96, now = now,
        ),
        post(
            "demo_post_8", FRIEND_3,
            "Je vends un jeu de jantes 18 pouces d'origine BMW, très bon état. Me contacter par message.",
            listOf("#annonce"), likes = 2, comments = 0, hoursAgo = 140, now = now,
        ),
    )

    private fun post(
        id: String,
        author: String,
        text: String,
        tags: List<String>,
        likes: Int,
        comments: Int,
        hoursAgo: Long,
        pinned: Boolean = false,
        now: Long,
    ) = PostEntity(
        id = id,
        authorId = author,
        authorName = nameOf(author),
        text = text,
        tags = tags,
        likeCount = likes,
        commentCount = comments,
        pinned = pinned,
        createdAt = now - hoursAgo * HOUR,
        updatedAt = now - hoursAgo * HOUR,
    )

    /** Comments matching the commentCount of the demo posts. */
    fun comments(now: Long): List<CommentEntity> = listOf(
        comment("demo_comment_1", "demo_post_1", FRIEND_2, "Je serai là avec la Clio !", now - 2 * HOUR),
        comment("demo_comment_2", "demo_post_1", FRIEND_4, "Parfait, j'amène deux amis du groupe JDM.", now - 1 * HOUR),
        comment("demo_comment_3", "demo_post_2", FRIEND_3, "Superbes photos, le jaune ressort vraiment bien.", now - 8 * HOUR),
    )

    private fun comment(id: String, postId: String, author: String, text: String, at: Long) =
        CommentEntity(id, postId, author, nameOf(author), text, createdAt = at, updatedAt = at)

    // ---------------------------------------------------------------- dates (Tunis time)

    /** [daysAhead] days after [now], at hour:minute local time in Tunis. */
    fun at(now: Long, daysAhead: Int, hour: Int, minute: Int): Long = Calendar.getInstance(TUNIS).apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, daysAhead)
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** The first Sunday at least [minDays] days after [now], at hour:minute in Tunis. */
    fun nextSunday(now: Long, minDays: Int, hour: Int, minute: Int): Long = Calendar.getInstance(TUNIS).apply {
        timeInMillis = at(now, minDays, hour, minute)
        while (get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY) add(Calendar.DAY_OF_YEAR, 1)
    }.timeInMillis
}
