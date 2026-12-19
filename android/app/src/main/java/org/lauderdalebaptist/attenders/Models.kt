package org.lauderdalebaptist.attenders

data class Helper(
    val id: String,
    val name: String,
)

data class Church(
    val id: String,
    val code: String,
    val name: String,
)

data class ChurchService(
    val id: String,
    val churchId: String,
    val name: String,
    val weekday: Int,
    val startTime: String,
    val sortOrder: Int,
)

data class Person(
    val id: String,
    val churchId: String,
    val firstName: String,
    val familyName: String,
    val lastName: String?,
) {
    fun displayName(): String {
        val last = lastName?.trim().orEmpty()
        return if (last.isEmpty()) {
            "$familyName, $firstName"
        } else {
            "$familyName, $firstName $last"
        }
    }
}

data class AttendanceSession(
    val id: String,
    val churchId: String,
    val serviceId: String,
    val serviceDate: String,
    val closedAt: String?,
)

data class Mark(
    val sessionId: String,
    val personId: String,
    val helperId: String,
    val markedAt: String,
)

data class Guess(
    val churchId: String,
    val serviceId: String,
    val serviceDate: String,
)

data class QueuedOp(
    val id: String,
    val type: String,
    val payloadJson: String,
)

data class AppState(
    val churches: List<Church> = emptyList(),
    val services: List<ChurchService> = emptyList(),
    val helpers: List<Helper> = emptyList(),
    val people: List<Person> = emptyList(),
    val sessions: List<AttendanceSession> = emptyList(),
    val marks: List<Mark> = emptyList(),
)
