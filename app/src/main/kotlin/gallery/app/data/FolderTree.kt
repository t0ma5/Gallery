// Folders inside folders, for those who turned it on
package gallery.app.data

// A folder with everything below it. own: its own photos only, null when it has none.
class Branch(val folder: Folder, val own: Folder?, val children: List<Branch>) {
    val key get() = folderKey(folder.volume, folder.path)
}

private val PinnedAndNewest = compareByDescending<Branch> { it.folder.isPinned }.thenByDescending { it.folder.newest }

// Never the number of a real folder, those are smaller
private fun idOf(key: String) = (1L shl 40) + (key.hashCode().toLong() and 0xffffffffL)

fun treeOf(folders: List<Folder>, pinned: Set<String> = emptySet()): List<Branch> =
    folders.groupBy { it.volume }.values.flatMap { inside ->
        // Photos at the very top of the storage are in no folder
        val (real, top) = inside.partition { it.path.endsWith('/') }
        top.map { Branch(it, it, emptyList()) } + branches(real, "", pinned)
    }.sortedWith(PinnedAndNewest)

private fun branches(inside: List<Folder>, above: String, pinned: Set<String>): List<Branch> =
    inside.filter { it.path != above }.groupBy { it.path.removePrefix(above).substringBefore('/') }
        .map { (name, below) -> branchOf(below, "$above$name/", pinned) }.sortedWith(PinnedAndNewest)

private fun branchOf(below: List<Folder>, path: String, pinned: Set<String>): Branch {
    val own = below.find { it.path == path }
    val children = branches(below, path, pinned)
    if (own != null && children.isEmpty()) return Branch(own, own, children)
    // Nothing to choose between: WhatsApp Images, not Android, media, com.whatsapp, WhatsApp, Media
    if (own == null && children.size == 1) return children[0]
    val newest = below.maxBy { it.newest }
    val key = folderKey(newest.volume, path)
    val folder = Folder(
        idOf(key), own?.name ?: path.trimEnd('/').substringAfterLast('/'), path, newest.volume,
        if (own?.hasOwnCover == true) own.cover else newest.cover, own?.hasOwnCover == true,
        below.sumOf { it.count }, below.sumOf { it.size }, newest.newest, key in pinned,
    )
    return Branch(folder, own, children)
}

// The folders that are open, from the top on, as far as they are still there
fun openBranches(tree: List<Branch>, keys: List<String>): List<Branch> {
    val open = ArrayList<Branch>()
    var level = tree
    for (key in keys) {
        val branch = level.find { it.key == key && it.children.isNotEmpty() } ?: break
        open += branch
        level = branch.children
    }
    return open
}
