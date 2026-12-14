package com.pokerlanka.radio_ceylon.data.model

import kotlinx.serialization.Serializable

@Serializable
data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val logo: String? = null,
    val isBookmarked: Boolean = false,
    val isCustom: Boolean = false
) {
    companion object {
        val initialChannels: List<Channel> = listOf(
            // Sinhala
            Channel(
                id = "hirufm",
                name = "හිරු FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/hirufmgarden",
                logo = "https://radio-ceylon.vercel.app/logos/png/hiru-fm-512.png"
            ),
            Channel(
                id = "sirasa",
                name = "සිරස FM",
                url = "https://mbc.thestreamtech.com:8087/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/sirasa-fm-512.png"
            ),
            Channel(
                id = "fmderana",
                name = "FM දෙරණ",
                url = "https://cp12.serverse.com/proxy/fmderana/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/fm-derana-512.png"
            ),
            Channel(
                id = "sha",
                name = "ෂා FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/shaafmgarden/stream/1/",
                logo = "https://radio-ceylon.vercel.app/logos/png/shaa-fm-512.png"
            ),
            Channel(
                id = "neth",
                name = "නෙත් FM",
                url = "https://cp11.serverse.com/proxy/nethfm/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/neth-fm-512.png"
            ),
            Channel(
                id = "siyatha",
                name = "සියත FM",
                url = "https://srv01.onlineradio.voaplus.com/siyathafm",
                logo = "https://radio-ceylon.vercel.app/logos/png/siyatha-fm-512.png"
            ),
            Channel(
                id = "yfm",
                name = "Y FM",
                url = "https://mbc.thestreamtech.com:7032/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/y-fm-512.png"
            ),
            Channel(
                id = "vfm",
                name = "වී FM",
                url = "https://dc1.serverse.com/proxy/fmlanka/stream/1/",
                logo = "https://radio-ceylon.vercel.app/logos/png/v-fm-512.png"
            ),
            Channel(
                id = "shree",
                name = "ශ්‍රී FM",
                url = "https://a3.asurahosting.com/listen/shreefm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/shree-fm-512.png"
            ),
            Channel(
                id = "rhythm-fm",
                name = "රිදම් FM",
                url = "https://dc02.onlineradio.voaplus.com/rhythmfm",
                logo = "https://radio-ceylon.vercel.app/logos/png/rhythm-fm-512.png"
            ),
            Channel(
                id = "ran-fm",
                name = "රන් FM",
                url = "https://a3.asurahosting.com/listen/ranfm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/ran-fm-512.png"
            ),
            Channel(
                id = "lakhada",
                name = "ලක්හඬ",
                url = "https://cp12.serverse.com/proxy/itnfm?mp=/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/lakhanda-512.png"
            ),
            Channel(
                id = "swadeshiya",
                name = "ස්වදේශීය සේවය",
                url = "https://stream.zeno.fm/yrmzpgy33d0uv",
                logo = "https://radio-ceylon.vercel.app/logos/png/swadeshiya-sewaya-512.png"
            ),
            Channel(
                id = "welada",
                name = "වෙළඳ සේවය",
                url = "https://stream.zeno.fm/fkq6fvc43d0uv.aac",
                logo = "https://radio-ceylon.vercel.app/logos/png/velenda-sewaya-512.png"
            ),
            Channel(
                id = "cityfm",
                name = "සිටි FM",
                url = "https://stream.zeno.fm/53g2h8033d0uv",
                logo = "https://radio-ceylon.vercel.app/logos/png/city-fm-512.png"
            ),
            Channel(
                id = "kandurata-fm",
                name = "කඳුරට සේවය",
                url = "https://stream.zeno.fm/ncrf3ma43d0uv",
                logo = "https://radio-ceylon.vercel.app/logos/png/kandurata-fm-512.png"
            ),
            Channel(
                id = "rajarata-sewaya",
                name = "රජරට සේවය",
                url = "https://stream.zeno.fm/dxes3p233d0uv",
                logo = "https://radio-ceylon.vercel.app/logos/png/rajarata-sewaya-512.png"
            ),
            Channel(
                id = "ruhunu-sewaya",
                name = "රුහුණු සේවය",
                url = "https://stream.zeno.fm/4b459vb43d0uv",
                logo = "https://radio-ceylon.vercel.app/logos/png/ruhunu-sewaya-512.png"
            ),
            Channel(
                id = "lakviru",
                name = "ලක්විරු",
                url = "https://cp11.serverse.com/proxy/kqxjpewq/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/lakviru-512.png"
            ),
            Channel(
                id = "kothmale-fm",
                name = "කොත්මලේ FM",
                url = "https://s11.myradiostream.com:25116/listen.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/kothmale-fm-512.png"
            ),
            Channel(
                id = "tnl-radio",
                name = "TNL ඉසිර",
                url = "http://124.43.10.122:8080/live",
                logo = "https://radio-ceylon.vercel.app/logos/png/tnl-radio-512.png"
            ),
            Channel(
                id = "radio-plus",
                name = "රේඩියෝ ප්ලස්",
                url = "https://altair.streamerr.co/stream/8036",
                logo = "https://radio-ceylon.vercel.app/logos/png/radio-plus-512.png"
            ),
            Channel(
                id = "parani-gee",
                name = "පැරණි ගී",
                url = "http://151.80.42.191:8288/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/parani-gee-512.png"
            ),
            Channel(
                id = "hadawatha-fm",
                name = "හදවත FM",
                url = "https://radio-station.hadawatha.lk/listen/hadawatha-fm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/hadawatha-fm-512.png"
            ),
            Channel(
                id = "jothi-fm",
                name = "ජෝති FM",
                url = "https://radio-station.hadawatha.lk/listen/jothi-fm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/jothi-fm-512.png"
            ),
            Channel(
                id = "prince-fm",
                name = "ප්‍රින්ස් FM",
                url = "https://radio-station.widhura.lk/listen/prince-fm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/prince-fm-512.png"
            ),
            Channel(
                id = "tikiri-radio",
                name = "ටිකිරි රේඩියෝ",
                url = "https://radio-station.widhura.lk/listen/tikiri-radio/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/tikiri-radio-512.png"
            ),

            // English
            Channel(
                id = "sunfm",
                name = "Sun FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/sunfmgarden",
                logo = "https://radio-ceylon.vercel.app/logos/png/sun-fm-512.png"
            ),
            Channel(
                id = "gold-fm",
                name = "Gold FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/goldfmgarden",
                logo = "https://radio-ceylon.vercel.app/logos/png/gold-fm-512.png"
            ),
            Channel(
                id = "yes-fm",
                name = "Yes FM",
                url = "https://mbc.thestreamtech.com:7056/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/yes-fm-512.png"
            ),
            Channel(
                id = "kiss-fm",
                name = "Kiss FM",
                url = "https://srv02.onlineradio.voaplus.com/kissfm",
                logo = "https://radio-ceylon.vercel.app/logos/png/kiss-fm-512.png"
            ),
            Channel(
                id = "e-fm",
                name = "E FM",
                url = "https://a3.asurahosting.com/listen/efm/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/e-fm-512.png"
            ),
            Channel(
                id = "legends-fm",
                name = "Legends 96.6",
                url = "https://mbc.thestreamtech.com:8585/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/legends-fm-512.png"
            ),
            Channel(
                id = "real-radio",
                name = "Real Radio",
                url = "https://dc02.onlineradio.voaplus.com/realfm",
                logo = "https://radio-ceylon.vercel.app/logos/png/real-radio-512.png"
            ),
            Channel(
                id = "lite-fm",
                name = "Lite 87.8",
                url = "https://srv01.onlineradio.voaplus.com/lite878",
                logo = "https://radio-ceylon.vercel.app/logos/png/lite-fm-512.png"
            ),
            Channel(
                id = "radio-sri-lanka",
                name = "Radio Sri Lanka",
                url = "http://220.247.227.20:8000/RSLstream",
                logo = "https://radio-ceylon.vercel.app/logos/png/radio-sri-lanka-512.png"
            ),
            Channel(
                id = "fox-fm",
                name = "FOX 91.4 FM",
                url = "http://142.132.250.174:7673/stream",
                logo = null
            ),
            Channel(
                id = "classic-radio",
                name = "Classic Radio",
                url = "https://cp11.serverse.com/proxy/classic/stream",
                logo = null
            ),
            Channel(
                id = "youth-fm",
                name = "Youth FM",
                url = "https://ec6.yesstreaming.net:1920/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/youth-fm-512.png"
            ),

            // Tamil
            Channel(
                id = "sooriyan-fm",
                name = "Sooriyan FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/sooriyanfmgarden",
                logo = "https://radio-ceylon.vercel.app/logos/png/sooriyan-fm-512.png"
            ),
            Channel(
                id = "shakthi-fm",
                name = "Shakthi FM",
                url = "https://mbc.thestreamtech.com:8086/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/shakthi-fm-512.png"
            ),
            Channel(
                id = "vasantham-fm",
                name = "Vasantham FM",
                url = "https://cp12.serverse.com/proxy/vasanthamfm?mp=/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/vasantham-fm-512.png"
            ),
            Channel(
                id = "star-fm",
                name = "Star FM",
                url = "https://stream.starfm.lk:12025/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/star-fm-512.png"
            ),
            Channel(
                id = "tamil-national-service",
                name = "Tamil National Service",
                url = "https://stream.zeno.fm/xekhrn4zetzuv",
                logo = null
            ),
            Channel(
                id = "thendral-fm",
                name = "Thendral FM",
                url = "http://220.247.227.20:8000/Threndralstream",
                logo = "https://radio-ceylon.vercel.app/logos/png/thendral-fm-512.png"
            ),
            Channel(
                id = "isai-fm",
                name = "Isai FM",
                url = "https://stream.tamilocean.com/isailive/",
                logo = "https://radio-ceylon.vercel.app/logos/png/isai-fm-512.png"
            ),
            Channel(
                id = "lankasri-fm",
                name = "Lankasri FM",
                url = "http://media2.lankasri.fm/;stream.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/lankasri-fm-512.png"
            ),

            // Religious
            Channel(
                id = "rangiri",
                name = "රංගිරි ශ්‍රී ලංකා",
                url = "https://rangiri.radioca.st/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/rangiri-512.png"
            ),
            Channel(
                id = "buddhistradio",
                name = "බෞද්ධයා ගුවන්විදුලිය",
                url = "http://uk14freenew.listen2myradio.com:20718/;",
                logo = "https://radio-ceylon.vercel.app/logos/png/buddhist-radio-512.png"
            ),
            Channel(
                id = "dhamsak-radio",
                name = "දම්සක් Radio",
                url = "https://radio-station.widhura.lk/listen/dhamsak-radio/radio.mp3",
                logo = "https://radio-ceylon.vercel.app/logos/png/dhamsak-radio-512.png"
            ),
            Channel(
                id = "muslim-vanoli",
                name = "Muslim Vanoli",
                url = "https://stream.muslimvanoli.com:1035/stream",
                logo = "https://radio-ceylon.vercel.app/logos/png/muslim-vanoli-512.png"
            ),
            Channel(
                id = "pirai-fm",
                name = "Pirai FM",
                url = "http://220.247.234.207:8000/piraistream",
                logo = null
            )
        )
    }
}
