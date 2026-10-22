package app.dhaal.reader

import app.dhaal.ai.AiPrompt
import app.dhaal.ai.AiPrompts
import app.dhaal.ai.AiTask

/** Dhaal AI on text from a book. Short prompts: small on-device models follow those best. */
object ReaderAi {
    private const val BASE = "You are Dhaal AI, a helpful reading assistant inside a private ebook reader. Answer clearly and briefly. If you are not sure, say so."

    fun prompt(task: String, text: String, title: String, lang: String): AiPrompt = when (task) {
        "define" -> AiPrompt(
            BASE,
            "From the book \"$title\". Give the meaning of \"${text.take(200)}\" as a short dictionary entry: " +
                "the part of speech, one or two plain definitions, and one example sentence. If it is a name or a phrase, explain it in one or two sentences.",
        )
        "translate" -> AiPrompt(BASE, "Translate this text into ${lang.ifBlank { "English" }}. Reply with only the translation.\n\n\"\"\"\n$text\n\"\"\"")
        "chapter" -> AiPrompt(
            BASE,
            "This is part of a chapter of the book \"$title\".\n\"\"\"\n$text\n\"\"\"\n\nSummarize it in 4-6 short bullet points: what happens and what matters. Don't add anything that is not in the text.",
        )
        else -> AiPrompts.selection(AiTask.Explain, text).let { AiPrompt(BASE, "From the book \"$title\".\n" + it.user) }
    }
}
