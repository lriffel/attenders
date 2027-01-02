package org.lauderdalebaptist.attenders

data class LastNameGroup(
    val heading: String,
    val people: List<Person>,
)

object Names {
    const val UNKNOWN_LAST_NAME = "Last Name Unknown"

    fun displayName(firstName: String, lastName: String?): String {
        val last = lastName?.trim().orEmpty()
        return if (last.isEmpty()) firstName.trim() else "${firstName.trim()} $last"
    }

    fun lastNameHeading(lastName: String?): String {
        val last = lastName?.trim().orEmpty()
        return if (last.isEmpty()) UNKNOWN_LAST_NAME else last
    }

    fun groupedByLastName(people: List<Person>): List<LastNameGroup> {
        val named = linkedMapOf<String, MutableList<Person>>()
        val unknown = mutableListOf<Person>()
        people.forEach { person ->
            val last = person.lastName?.trim().orEmpty()
            if (last.isEmpty()) {
                unknown.add(person)
            } else {
                named.getOrPut(last.lowercase()) { mutableListOf() }.add(person)
            }
        }
        val groups = named.values.map { members ->
            val sorted = members.sortedBy { it.firstName.lowercase() }
            LastNameGroup(sorted.first().lastName!!.trim(), sorted)
        }.sortedBy { it.heading.lowercase() }.toMutableList()
        if (unknown.isNotEmpty()) {
            groups.add(
                LastNameGroup(
                    UNKNOWN_LAST_NAME,
                    unknown.sortedBy { it.firstName.lowercase() },
                )
            )
        }
        return groups
    }

    fun splitIntoColumns(groups: List<LastNameGroup>): Pair<List<LastNameGroup>, List<LastNameGroup>> {
        val left = mutableListOf<LastNameGroup>()
        val right = mutableListOf<LastNameGroup>()
        var leftRows = 0
        var rightRows = 0
        groups.forEach { group ->
            val height = 1 + group.people.size
            if (leftRows <= rightRows) {
                left.add(group)
                leftRows += height
            } else {
                right.add(group)
                rightRows += height
            }
        }
        return left to right
    }
}
