import com.novelreader.app.mergeEpubs
import com.novelreader.app.spineSize
import java.io.File

/**
 * merge <out> <id> <part>...            writes the parts as one EPUB and prints each part's page count.
 * append <out> <base> (<part> <pages>)... adds the listed pages of each part to base and prints the new count.
 */
fun main(args: Array<String>) {
    if (args[0] == "append") {
        val additions = args.drop(3).chunked(2).map { (file, pages) -> File(file) to pages.split(',').map { it.toInt() }.toSet() }
        println(appendEpub(File(args[2]), additions, File(args[1])))
    } else {
        val parts = args.drop(3).map(::File)
        mergeEpubs(parts, File(args[1]), args[2])
        println(parts.joinToString(" ") { spineSize(it).toString() })
    }
}
