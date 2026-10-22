package app.dhaal.ai

/** What you can ask Dhaal AI to do. Prompts are short: small on-device models follow those best. */
enum class AiTask(val label: String, val needsPage: Boolean) {
    Summary("Summarize", true),
    KeyPoints("Key points", true),
    Explain("Explain simply", true),
    ScamCheck("Is this a scam?", true),
    TranslateHindi("हिंदी में", true),
    Ask("Ask about this page", true),
    Chat("Ask anything", false),
    TidyTabs("Tidy my tabs", false),
    Improve("Improve writing", false),
}

data class AiPrompt(val system: String, val user: String)

object AiPrompts {
    private const val BASE = "You are Dhaal AI, a helpful assistant inside a private web browser. Answer clearly and briefly. If you are not sure, say so."

    fun page(task: AiTask, title: String, url: String, text: String, question: String = ""): AiPrompt {
        val page = "Page title: $title\nAddress: $url\nPage text:\n\"\"\"\n$text\n\"\"\""
        return when (task) {
            AiTask.Summary -> AiPrompt(BASE, "$page\n\nSummarize this page in 3 short sentences.")
            AiTask.KeyPoints -> AiPrompt(BASE, "$page\n\nList the 5 most important points of this page as short bullet points.")
            AiTask.Explain -> AiPrompt(BASE, "$page\n\nExplain what this page is about in simple words, as if to a 12-year-old.")
            AiTask.TranslateHindi -> AiPrompt(BASE + " Reply in Hindi (Devanagari script).", "$page\n\nइस पेज का सार 3-4 वाक्यों में हिंदी में बताइए।")
            AiTask.ScamCheck -> AiPrompt(
                BASE + " You help people in India spot online scams.",
                "$page\n\nCheck this page for scam or phishing signs: urgent payment or KYC requests, prizes or lotteries, " +
                    "asking for OTP, PIN, card or UPI details, too-good-to-be-true offers, fake customer care, a web address " +
                    "that doesn't match the brand, or pressure to act fast.\n" +
                    "Start your answer with one of: LOOKS SAFE, BE CAREFUL, or LIKELY SCAM. Then give the reasons in 2-4 short bullet points.",
            )
            AiTask.Ask -> AiPrompt(BASE + " Answer only from the page text. If the page doesn't say, reply that the page doesn't mention it.", "$page\n\nQuestion: $question")
            else -> chat(question)
        }
    }

    fun chat(question: String) = AiPrompt(BASE, question)

    fun selection(task: AiTask, text: String) = when (task) {
        AiTask.Improve -> AiPrompt(BASE, "Rewrite this text so it is clear, correct and polite. Keep the same language and meaning. Reply with only the rewritten text.\n\n\"\"\"\n$text\n\"\"\"")
        AiTask.Summary -> AiPrompt(BASE, "Summarize this text in 2-3 sentences:\n\n\"\"\"\n$text\n\"\"\"")
        AiTask.TranslateHindi -> AiPrompt(BASE, "Translate this text into Hindi (Devanagari). Reply with only the translation.\n\n\"\"\"\n$text\n\"\"\"")
        else -> AiPrompt(BASE, "Explain this in simple words:\n\n\"\"\"\n$text\n\"\"\"")
    }

    fun tidyTabs(tabs: List<Pair<String, String>>) = AiPrompt(
        BASE,
        "Here are my open browser tabs (title — site):\n" +
            tabs.mapIndexed { i, (t, h) -> "${i + 1}. $t — $h" }.joinToString("\n") +
            "\n\nGroup them into 2-5 topics. For each topic write the topic name, then the tab numbers in it. Finally, say which tabs look done and could be closed.",
    )
}
