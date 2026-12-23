package dev.tara.engine

import java.time.LocalDateTime

/** The imaginary phone and moment every engine test runs on: Tuesday 22 December 2026, 2:30 pm. */
object Phone {
    val now: LocalDateTime = LocalDateTime.of(2026, 12, 22, 14, 30)

    val apps = """
        WhatsApp=com.whatsapp|YouTube=com.google.android.youtube|YT Music=com.google.android.apps.youtube.music|Spotify=com.spotify.music|Chrome=com.android.chrome|Instagram=com.instagram.android
        Camera=com.android.camera2|Settings=com.android.settings|Gmail=com.google.android.gm|Maps=com.google.android.apps.maps|Photos=com.google.android.apps.photos|Calculator=com.google.android.calculator
        Clock=com.google.android.deskclock|Calendar=com.google.android.calendar|Phone=com.google.android.dialer|Messages=com.google.android.apps.messaging|Contacts=com.google.android.contacts
        Play Store=com.android.vending|Files=com.google.android.documentsui|Telegram=org.telegram.messenger|Snapchat=com.snapchat.android|Netflix=com.netflix.mediaclient|Amazon=in.amazon.mShop.android.shopping
        Flipkart=com.flipkart.android|Swiggy=in.swiggy.android|Zomato=com.application.zomato|Google Pay=com.google.android.apps.nbu.paisa.user|PhonePe=com.phonepe.app|Paytm=net.one97.paytm
        LinkedIn=com.linkedin.android|X=com.twitter.android|Reddit=com.reddit.frontpage|Discord=com.discord|Notion=notion.id|Keep Notes=com.google.android.keep|Uber=com.ubercab|Ola=com.olacabs.customer
        Duolingo=com.duolingo|Candy Crush Saga=com.king.candycrushsaga|Free Fire MAX=com.dts.freefiremax|MX Player=com.mxtech.videoplayer.ad|Truecaller=com.truecaller|Google=com.google.android.googlequicksearchbox
    """.trim().split('|', '\n').map { it.trim().split('=').let { (l, i) -> AppName(l, i) } }

    val people = listOf(
        Person("Amma", listOf("+919800000001"), true), Person("Priya Sharma", listOf("+919800000002"), true), Person("Rahul", listOf("+919800000003")),
        Person("Rohit Verma", listOf("+919800000004")), Person("Kartik", listOf("+919800000005")), Person("Dr Mehta", listOf("+919800000006")),
        Person("Papa", listOf("+919800000007"), true), Person("Sneha Rao", listOf("+919800000008")), Person("Pizza Corner", listOf("+918000000009"))
    )

    val routines = listOf(
        Routine("r-study", "Study", listOf(Act.Search("$ITEM explained", Site.YOUTUBE), Act.Quiet(Switch.ON), Act.Timer(1500)), sample = "Astronomy"),
        Routine("r-night", "Wind down", listOf(Act.Quiet(Switch.ON), Act.Brightness(Level(15)))),
    )

    val lexicon = Lexicon.of(apps, people, routines)
    val reader = Reader(lexicon) { now }
}
