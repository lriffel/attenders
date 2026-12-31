package org.lauderdalebaptist.attenders

object Names {
    fun familyNameFor(firstName: String, lastName: String?, group: String? = null): String {
        val grouped = group?.trim().orEmpty()
        if (grouped.isNotEmpty()) return grouped
        val last = lastName?.trim().orEmpty()
        if (last.isNotEmpty()) return last
        return "(${firstName.trim()})"
    }

    fun defaultFamilyName(firstName: String, lastName: String?): String =
        familyNameFor(firstName, lastName, null)

    fun customGroup(firstName: String, lastName: String?, familyName: String): String {
        val family = familyName.trim()
        val default = defaultFamilyName(firstName, lastName)
        return if (family.equals(default, ignoreCase = true)) "" else family
    }

    fun customGroup(person: Person): String =
        customGroup(person.firstName, person.lastName, person.familyName)

    fun displayName(firstName: String, lastName: String?, familyName: String): String {
        val last = lastName?.trim().orEmpty()
        val name = if (last.isEmpty()) firstName.trim() else "${firstName.trim()} $last"
        val group = customGroup(firstName, lastName, familyName)
        return if (group.isEmpty()) name else "$group, $name"
    }
}
