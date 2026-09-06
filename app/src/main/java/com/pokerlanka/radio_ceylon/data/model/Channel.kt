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
            Channel(
                id = "sirasa",
                name = "සිරස",
                url = "https://mbc.thestreamtech.com:8087/index.html",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873077/fm_radio/sirasa_logo.jpg"
            ),
            Channel(
                id = "lakviru",
                name = "ලක්විරු",
                url = "https://cp11.serverse.com/proxy/kqxjpewq/stream",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873157/fm_radio/lakviru_logo.jpg"
            ),
            Channel(
                id = "rangiri",
                name = "රංගිරි",
                url = "https://rangiri.radioca.st/stream?type=http&nocache=112730",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873212/fm_radio/rangiri_logo.jpg"
            ),
            Channel(
                id = "swadeshiya",
                name = "ස්වදේශීය සේවය",
                url = "https://stream.zeno.fm/yrmzpgy33d0uv",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873428/fm_radio/swadeshiya_logo.jpg"
            ),
            Channel(
                id = "sha",
                name = "ෂා FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/shaafmgarden/stream/1/",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873679/fm_radio/Shaafmlogo.png"
            ),
            Channel(
                id = "lak",
                name = "ලක් FM",
                url = "https://s1.voscast.com:10531/lakfm.fm",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1743340997/fm_radio/lakfm.jpg"
            ),
            Channel(
                id = "neth",
                name = "නෙත් FM",
                url = "https://cp11.serverse.com/proxy/nethfm/stream",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873758/fm_radio/neth_logo.jpg"
            ),
            Channel(
                id = "siyatha",
                name = "සියත FM",
                url = "https://srv01.onlineradio.voaplus.com/siyathafm",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741873897/fm_radio/siyatha_logo.webp"
            ),
            Channel(
                id = "vfm",
                name = "වී FM",
                url = "https://dc1.serverse.com/proxy/fmlanka/stream/1/",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874028/fm_radio/v_logo.jpg"
            ),
            Channel(
                id = "welada",
                name = "වෙළඳ සේවය",
                url = "https://stream.zeno.fm/fkq6fvc43d0uv.aac",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874108/fm_radio/welada_sewaya_logo.jpg"
            ),
            Channel(
                id = "cityfm",
                name = "සිටි FM",
                url = "https://stream.zeno.fm/53g2h8033d0uv",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874205/fm_radio/city_fm_logo.jpg"
            ),
            Channel(
                id = "lakhada",
                name = "ලක්හඩ",
                url = "https://cp12.serverse.com/proxy/itnfm?mp=/stream",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874265/fm_radio/lakhada_logo.jpg"
            ),
            Channel(
                id = "shree",
                name = "ශ්‍රී FM",
                url = "http://207.148.74.192:7860/stream2.mp3",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874322/fm_radio/shree_logo.jpg"
            ),
            Channel(
                id = "yfm",
                name = "Y FM",
                url = "https://mbc.thestreamtech.com:7032/",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741984876/fm_radio/yfm.jpg"
            ),
            Channel(
                id = "fmderana",
                name = "FM දෙරණ",
                url = "https://cp12.serverse.com/proxy/fmderana/stream",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874412/fm_radio/fm_derana_logo.webp"
            ),
            Channel(
                id = "hirufm",
                name = "හිරු FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/hirufmgarden",
                logo = "https://res.cloudinary.com/dgly8b9lq/image/upload/v1741874559/fm_radio/hiru_logo.jpg"
            ),
            Channel(
                id = "sunfm",
                name = "Sun FM",
                url = "https://radio.lotustechnologieslk.net:2020/stream/sunfmgarden",
                logo = "https://www.sunfm.lk/images/lllistenlivelogo.jpg"
            ),
            Channel(
                id = "buddhistradio",
                name = "බෞද්ධයා ගුවන්විදුලිය",
                url = "http://uk14freenew.listen2myradio.com:20718/;",
                logo = "https://thebuddhistradio.radio12345.com/users.img/2789622/37/87/628394002794.jpg"
            )
        )
    }
}
