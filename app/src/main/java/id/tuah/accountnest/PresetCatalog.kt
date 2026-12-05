package id.tuah.accountnest

/**
 * Katalog preset layanan web resmi. 35 preset bawaan dipertahankan,
 * ditambah kategori baru (Keuangan, Kerja, Belanja, Hiburan, Belajar,
 * Berita) sehingga total 50+. Preset hanya berisi URL resmi — tanpa
 * afiliasi, tanpa pelacakan.
 */
object PresetCatalog {
    const val CAT_AI = "AI"
    const val CAT_SOSMED = "Media Sosial"
    const val CAT_AKUN = "Akun"
    const val CAT_KEUANGAN = "Keuangan"
    const val CAT_KERJA = "Kerja"
    const val CAT_BELANJA = "Belanja"
    const val CAT_HIBURAN = "Hiburan"
    const val CAT_BELAJAR = "Belajar"
    const val CAT_BERITA = "Berita"

    val CATEGORIES = listOf(
        CAT_AI, CAT_SOSMED, CAT_AKUN, CAT_KEUANGAN, CAT_KERJA,
        CAT_BELANJA, CAT_HIBURAN, CAT_BELAJAR, CAT_BERITA,
    )

    data class Preset(val service: String, val url: String, val category: String, val colorIndex: Int)

    val PRESETS: List<Preset> = listOf(
        // AI (26)
        Preset("Muse", "https://muse.ai", CAT_AI, 0),
        Preset("ChatGPT", "https://chatgpt.com", CAT_AI, 5),
        Preset("Gemini", "https://gemini.google.com", CAT_AI, 1),
        Preset("Claude", "https://claude.ai", CAT_AI, 4),
        Preset("Flow", "https://labs.google/fx/tools/flow", CAT_AI, 2),
        Preset("Suno", "https://suno.com", CAT_AI, 6),
        Preset("ElevenLabs", "https://elevenlabs.io", CAT_AI, 7),
        Preset("Dola", "https://www.dola.com", CAT_AI, 3),
        Preset("Perplexity", "https://www.perplexity.ai", CAT_AI, 0),
        Preset("DeepSeek", "https://chat.deepseek.com", CAT_AI, 1),
        Preset("Grok", "https://grok.com", CAT_AI, 7),
        Preset("Microsoft Copilot", "https://copilot.microsoft.com", CAT_AI, 2),
        Preset("Poe", "https://poe.com", CAT_AI, 3),
        Preset("Meta AI", "https://www.meta.ai", CAT_AI, 5),
        Preset("Mistral Le Chat", "https://chat.mistral.ai", CAT_AI, 4),
        Preset("Kimi", "https://www.kimi.com", CAT_AI, 6),
        Preset("Qwen Chat", "https://chat.qwen.ai", CAT_AI, 2),
        Preset("Manus", "https://manus.im", CAT_AI, 7),
        Preset("NotebookLM", "https://notebooklm.google.com", CAT_AI, 6),
        Preset("Leonardo AI", "https://leonardo.ai", CAT_AI, 3),
        Preset("Ideogram", "https://ideogram.ai", CAT_AI, 0),
        Preset("Runway", "https://runwayml.com", CAT_AI, 7),
        Preset("Kling AI", "https://klingai.com", CAT_AI, 5),
        Preset("Luma", "https://lumalabs.ai/dream-machine", CAT_AI, 3),
        Preset("HeyGen", "https://www.heygen.com", CAT_AI, 2),
        Preset("Gamma", "https://gamma.app", CAT_AI, 4),
        // Media Sosial (6)
        Preset("YouTube", "https://www.youtube.com", CAT_SOSMED, 4),
        Preset("Instagram", "https://www.instagram.com", CAT_SOSMED, 3),
        Preset("TikTok", "https://www.tiktok.com", CAT_SOSMED, 7),
        Preset("Facebook", "https://www.facebook.com", CAT_SOSMED, 1),
        Preset("WhatsApp Web", "https://web.whatsapp.com", CAT_SOSMED, 5),
        Preset("X", "https://x.com", CAT_SOSMED, 7),
        // Akun (3)
        Preset("Gmail", "https://mail.google.com", CAT_AKUN, 4),
        Preset("Google Drive", "https://drive.google.com", CAT_AKUN, 6),
        Preset("Google Calendar", "https://calendar.google.com", CAT_AKUN, 1),
        // Keuangan (baru)
        Preset("BCA Mobile Web", "https://www.bca.co.id", CAT_KEUANGAN, 1),
        Preset("DANA", "https://www.dana.id", CAT_KEUANGAN, 1),
        Preset("OVO", "https://www.ovo.id", CAT_KEUANGAN, 2),
        Preset("GoPay", "https://gopay.co.id", CAT_KEUANGAN, 0),
        Preset("Bibit", "https://bibit.id", CAT_KEUANGAN, 5),
        // Kerja (baru)
        Preset("Notion", "https://www.notion.so", CAT_KERJA, 7),
        Preset("Trello", "https://trello.com", CAT_KERJA, 1),
        Preset("Slack", "https://slack.com", CAT_KERJA, 2),
        Preset("Canva", "https://www.canva.com", CAT_KERJA, 3),
        Preset("Google Docs", "https://docs.google.com", CAT_KERJA, 1),
        // Belanja (baru)
        Preset("Tokopedia", "https://www.tokopedia.com", CAT_BELANJA, 5),
        Preset("Shopee", "https://shopee.co.id", CAT_BELANJA, 4),
        Preset("Lazada", "https://www.lazada.co.id", CAT_BELANJA, 1),
        Preset("Bukalapak", "https://www.bukalapak.com", CAT_BELANJA, 4),
        // Hiburan (baru)
        Preset("Spotify", "https://open.spotify.com", CAT_HIBURAN, 5),
        Preset("Netflix", "https://www.netflix.com", CAT_HIBURAN, 4),
        Preset("Vidio", "https://www.vidio.com", CAT_HIBURAN, 1),
        // Belajar (baru)
        Preset("Duolingo", "https://www.duolingo.com", CAT_BELAJAR, 5),
        Preset("Coursera", "https://www.coursera.org", CAT_BELAJAR, 1),
        Preset("Khan Academy", "https://www.khanacademy.org", CAT_BELAJAR, 5),
        // Berita (baru)
        Preset("Kompas", "https://www.kompas.com", CAT_BERITA, 1),
        Preset("Detik", "https://www.detik.com", CAT_BERITA, 4),
    )
}
