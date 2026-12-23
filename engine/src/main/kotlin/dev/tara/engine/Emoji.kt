package dev.tara.engine

/** "Send her a knife emoji" means 🔪 and not the words. */
object Emoji {
    private val known: Map<String, String> = """
        ❤️ heart/love/red heart/dil|💔 broken heart/heartbreak|😍 heart eyes/in love/loving|😘 kiss/kissing/flying kiss|🥰 smiling with hearts|😂 laughing/laugh/laughing crying/crying laughing/lol/tears of joy|🤣 rolling/rofl|😭 crying/cry/loud crying|😢 sad/tear|😞 disappointed
        😠 angry/mad|😡 very angry/red angry|😊 smile/smiling/happy|😀 grinning/grin|😁 teeth|😉 wink/winking|😎 cool/sunglasses|🥳 party/partying|🎉 celebration/confetti/celebrate/congratulations|👏 clap/clapping/applause
        🙏 pray/praying/folded hands/namaste/thanks/please|👍 thumbs up/thumb/like|👎 thumbs down/dislike|👌 ok/okay/perfect|💪 muscle/strong/biceps|🔥 fire/lit|💯 hundred/100|👀 eyes/looking|💀 skull/dead|👻 ghost|💩 poop|🤡 clown
        🤔 thinking/think|🤷 shrug|🤦 facepalm|😴 sleeping/sleep/sleepy|🤒 sick/fever|🤗 hug/hugging|☺️ blush/shy|😜 tongue/crazy|😮 surprised/shocked/wow|😱 scared/scream/screaming|😈 devil/evil|😇 angel/innocent|🙄 eye roll/rolling eyes|😬 awkward|🥺 pleading/puppy eyes|😏 smirk|🤯 mind blown|🥵 hot/sweating|🥶 cold/freezing
        👋 wave/waving/bye/hello/hi|🤝 handshake/deal|✌️ peace/victory|👊 fist/punch|🤞 fingers crossed|💃 dance/dancing/dancer|🌹 rose|🌸 flower|💐 bouquet|☀️ sun/sunny|🌙 moon|⭐ star|✨ sparkles/sparkle|🌈 rainbow|🌧️ rain|❄️ snow|⚡ lightning/thunder|🌊 water/ocean/sea
        🎂 cake/birthday/birthday cake|🎁 gift/present|🎈 balloon|🍕 pizza|🍔 burger|☕ coffee/chai/tea|🍺 beer|🍫 chocolate|🍦 ice cream|🍎 apple|🥭 mango|🍗 chicken|🍛 curry/biryani
        🐶 dog/puppy|🐱 cat|🐒 monkey|🐍 snake|🦁 lion|🐯 tiger|🐘 elephant|🦋 butterfly|🐷 pig|🐔 hen|🐟 fish
        🚗 car|🏍️ bike/motorcycle|✈️ plane/aeroplane/airplane/flight|🚀 rocket|🚂 train|💰 money|📱 phone/mobile|📚 books/book|📷 camera|🎵 music/song|⚽ football|🏏 cricket|🏆 trophy|💣 bomb|🔫 gun|🔪 knife|⚔️ sword|👑 crown|💎 diamond|💍 ring|🏠 house/home|⏰ alarm/clock|✅ tick/check|❌ cross/wrong|❓ question|⚠️ warning|🇮🇳 india/indian flag/flag of india
    """.trim().split('|', '\n').map { it.trim() }.filter { ' ' in it }.flatMap { row -> row.substringAfter(' ').split('/').map { it to row.substringBefore(' ') } }.toMap()

    private val asked = Regex("^(?:a |an |the |one |some )?(?:(two|three|four|five|2|3|4|5) )?(.+?) (?:emoji|emojis|emoticon|smiley|smileys)(?: (?:please|now))?$")
    private val count = mapOf("two" to 2, "2" to 2, "three" to 3, "3" to 3, "four" to 4, "4" to 4, "five" to 5, "5" to 5)

    /** The emoji itself when [text] is nothing but its name, "knife emoji". Null when it is anything else, or one that isn't known here. */
    fun of(text: String): String? {
        val m = asked.matchEntire(Names.plain(text)) ?: return null; val name = m.groupValues[2].removeSuffix(" face").removePrefix("a ").trim()
        val sign = known[name] ?: known[name.removeSuffix("s")] ?: return null
        return sign.repeat(count[m.groupValues[1]] ?: 1)
    }
    fun named(text: String) = Regex("(?i)\\b(?:emojis?|emoticons?|smileys?)\\b").containsMatchIn(text)
}
