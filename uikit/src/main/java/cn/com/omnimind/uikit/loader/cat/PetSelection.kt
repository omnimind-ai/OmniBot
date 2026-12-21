package cn.com.omnimind.uikit.loader.cat

import java.io.File

/** Resolve legacy defaults on read. A missing user file may become available again. */
data class PetSelection(val id: String, val path: String) {
    companion object {
        const val PATH_KEY = "pet_overlay_image_path"
        const val ID_KEY = "pet_overlay_selected_id"
        val DEFAULT = PetSelection("builtin:dafeiyu", "")

        fun resolve(id: String?, path: String?): PetSelection {
            val selected = id?.trim().orEmpty()
            val file = path?.trim().orEmpty()
            if (selected == DEFAULT.id || selected == "builtin:xiaowan" ||
                file.isEmpty() || file == "__builtin_xiaowan__" || !File(file).isFile
            ) return DEFAULT
            return PetSelection(selected.ifEmpty { "custom:$file" }, file)
        }
    }
}
