// Names for many photos at once: Lapland 001.jpg, Lapland 002.jpg
package gallery.app.data

private const val LEAST_DIGITS = 3

// The oldest first. all: every photo there is, as a name can only be there once in a folder. When one of the names belongs to
// another photo already, the numbers go on after the highest one. By the number of the photo.
fun numberedNames(photos: List<Photo>, name: String, all: List<Photo>): Map<Long, String> {
    val inOrder = photos.sortedWith(compareBy({ it.taken }, { it.id }))
    fun namesFrom(start: Long): Map<Long, String> {
        val digits = maxOf(LEAST_DIGITS, (start + photos.size - 1).toString().length)
        return inOrder.mapIndexed { i, photo ->
            // The ending stays, or other apps would no longer know what it is
            val ending = photo.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            photo.id to "$name ${(start + i).toString().padStart(digits, '0')}$ending"
        }.toMap()
    }
    // On phones Lake.jpg and lake.JPG are the same
    fun keyOf(photo: Photo, name: String) = folderKey(photo.volume, photo.path) + name.lowercase()
    val folders = photos.mapTo(HashSet()) { folderKey(it.volume, it.path) }
    val there = all.filter { folderKey(it.volume, it.path) in folders }
    val owners = there.associate { keyOf(it, it.name) to it.id }
    val names = namesFrom(1)
    if (photos.none { photo -> owners[keyOf(photo, names.getValue(photo.id))].let { it != null && it != photo.id } }) return names
    val numbered = Regex(Regex.escape(name) + """ (\d{1,9})(\..*)?""", RegexOption.IGNORE_CASE)
    val highest = there.maxOf { numbered.matchEntire(it.name)?.groupValues?.get(1)?.toLong() ?: 0 }
    return namesFrom(highest + 1)
}
