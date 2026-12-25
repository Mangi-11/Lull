package io.github.mangi.lull.hook.translation

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 优先使用长帖全文，普通文本作为没有 NotePost 时的回退；所有成员均由 DexKit 描述符在发现阶段确定。 */
internal class OriginalPostTextReader(
    private val postField: Field,
    private val regularTextGetter: Method,
    private val notePostGetter: Method,
    private val noteResultField: Field,
    private val noteTextField: Field,
) {
    init {
        require(!Modifier.isStatic(postField.modifiers)) { "Invalid presenter post field: $postField" }
        require(
            regularTextGetter.declaringClass.isAssignableFrom(postField.type) &&
                regularTextGetter.parameterCount == 0 &&
                regularTextGetter.returnType == String::class.java,
        ) { "Invalid post regular text getter: $regularTextGetter for ${postField.type.name}" }
        require(
            notePostGetter.declaringClass.isAssignableFrom(postField.type) &&
                notePostGetter.parameterCount == 0 &&
                notePostGetter.returnType == noteResultField.declaringClass,
        ) { "Invalid post NotePost getter: $notePostGetter for ${postField.type.name}" }
        require(
            noteResultField.type.isAssignableFrom(noteTextField.declaringClass) &&
                noteTextField.type == String::class.java,
        ) { "Invalid NotePost text fields: $noteResultField -> $noteTextField" }
    }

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
}
