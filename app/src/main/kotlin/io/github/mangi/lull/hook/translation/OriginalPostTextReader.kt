package io.github.mangi.lull.hook.translation

import io.github.mangi.lull.core.fieldOfType
import io.github.mangi.lull.core.requireSingle
import java.lang.reflect.Field
import java.lang.reflect.Method

/** 优先使用长帖全文，普通文本作为没有 NotePost 时的回退。 */
internal class OriginalPostTextReader private constructor(
    private val postField: Field,
    private val regularTextGetter: Method,
    private val notePostGetter: Method,
    private val noteResultField: Field,
    private val noteTextField: Field,
) {
    fun read(presenter: Any): String? {
        val post = postField.get(presenter) ?: return null
        val regular = regularTextGetter.invoke(post) as? String
        val notePost = notePostGetter.invoke(post)
        val noteResult = notePost?.let { noteResultField.get(it) }
        val noteText = if (noteTextField.declaringClass.isInstance(noteResult)) {
            noteTextField.get(noteResult) as? String
        } else {
            null
        }
        return listOfNotNull(noteText, regular).filter(String::isNotBlank).maxByOrNull(String::length)
    }

    companion object {
        fun resolve(postField: Field, noteClass: Class<*>, contentClass: Class<*>): OriginalPostTextReader {
            val postClass = postField.type
            val noteGetter = postClass.methods.filter { it.parameterCount == 0 && it.returnType == noteClass }
                .requireSingle("${postClass.name} note post getter").apply { isAccessible = true }
            return OriginalPostTextReader(
                postField.apply { isAccessible = true },
                postClass.getMethod("getText").apply { isAccessible = true },
                noteGetter,
                noteClass.fieldOfType(checkNotNull(contentClass.superclass)),
                contentClass.fieldOfType(String::class.java),
            )
        }
    }
}
