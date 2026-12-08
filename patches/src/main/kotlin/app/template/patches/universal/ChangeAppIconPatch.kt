package app.template.patches.universal

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.imageOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceFile
import app.morphe.patcher.patch.stringOption
import org.w3c.dom.Element
import java.io.File

private const val ICON = "universal_custom_icon"
private val PNG_HEADER = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

@Suppress("unused")
val changeAppIconPatch = patch(
    name = "Change app icon",
    description = "Replaces the launcher icon of any app with your own PNG.",
    default = false,
) {
    // No compatibleWith block, so the patch is universal.

    val iconPath by imageOption(
        key = "customIcon",
        title = "Custom icon",
        description = "A square PNG, ideally 1024x1024.",
        required = false,
        allowedExtensions = listOf("png"),
    )

    val padding by stringOption(
        key = "iconPadding",
        default = "17",
        values = mapOf("None (full bleed)" to "0", "Small" to "10", "Normal" to "17", "Large" to "24"),
        title = "Icon padding",
        description = "Percent of space added on each side. Use None if your PNG already has a background.",
        required = false,
    )

    val background by stringOption(
        key = "iconBackground",
        default = "#000000",
        title = "Background color",
        description = "Hex color shown behind transparent areas, for example #000000.",
        required = false,
    )

    execute {
        val path = iconPath?.trim()
        if (path.isNullOrEmpty()) throw PatchException("Choose a PNG in the 'Custom icon' option.")

        val source = File(path)
        if (!source.isFile || !source.canRead()) throw PatchException("Cannot read the icon file: $path")

        val bytes = source.readBytes()
        if (bytes.size < 8 || !bytes.copyOf(8).contentEquals(PNG_HEADER)) {
            throw PatchException("The custom icon must be a real PNG file.")
        }

        val color = background?.trim() ?: "#000000"
        if (!color.matches(Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))) {
            throw PatchException("Background color must look like #RRGGBB or #AARRGGBB.")
        }

        val inset = padding?.trim()?.toIntOrNull()?.takeIf { it in 0..40 }
            ?: throw PatchException("Icon padding must be a number from 0 to 40.")

        fun target(file: String) = resourceFile(file).also { it.parentFile?.mkdirs() }

        // Android 7.1 and older.
        target("res/mipmap-xxxhdpi/$ICON.png").writeBytes(bytes)

        // Android 8+ adaptive icon.
        target("res/drawable-nodpi/${ICON}_source.png").writeBytes(bytes)

        target("res/drawable-v26/${ICON}_foreground.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <inset xmlns:android="http://schemas.android.com/apk/res/android"
                android:drawable="@drawable/${ICON}_source"
                android:inset="$inset%" />
            """.trimIndent(),
        )

        target("res/drawable-v26/${ICON}_background.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <shape xmlns:android="http://schemas.android.com/apk/res/android">
                <solid android:color="$color" />
            </shape>
            """.trimIndent(),
        )

        target("res/mipmap-anydpi-v26/$ICON.xml").writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@drawable/${ICON}_background" />
                <foreground android:drawable="@drawable/${ICON}_foreground" />
            </adaptive-icon>
            """.trimIndent(),
        )

        document("AndroidManifest.xml").use { manifest ->
            fun Element.useCustomIcon() {
                setAttribute("android:icon", "@mipmap/$ICON")
                setAttribute("android:roundIcon", "@mipmap/$ICON")
            }

            fun elements(tag: String): List<Element> {
                val nodes = manifest.getElementsByTagName(tag)
                return (0 until nodes.length).map { nodes.item(it) as Element }
            }

            elements("application").single().useCustomIcon()

            // Launcher entries can override the application icon, so replace those too.
            (elements("activity") + elements("activity-alias"))
                .filter { component ->
                    val categories = component.getElementsByTagName("category")
                    (0 until categories.length).any {
                        val category = (categories.item(it) as Element).getAttribute("android:name")
                        category == "android.intent.category.LAUNCHER" ||
                            category == "android.intent.category.LEANBACK_LAUNCHER"
                    }
                }
                .forEach { it.useCustomIcon() }
        }
    }
}
feat: add change app icon patch
