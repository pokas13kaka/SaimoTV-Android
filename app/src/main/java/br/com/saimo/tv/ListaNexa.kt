package br.com.saimo.tv

import java.text.Normalizer

/** Separação dos canais conforme a lista_canais_nexa.pdf. */
object ListaNexa {
    private val grupos = mapOf(
        "Filmes" to "HBO,HBO 2,HBO Plus,HBO Family,HBO Signature,HBO Mundi,HBO Pop,HBO Xtreme,Telecine Premium,Telecine Action,Telecine Touch,Telecine Pipoca,Telecine Cult,Telecine Fun,Megapix,TNT,TNT Novelas,Space,Cinemax,Studio Universal,Universal TV,Paramount Network,Sony Movies",
        "Séries" to "Warner Channel,Warner,Sony Channel,AXN,FX,FXM,A&E,Comedy Central,Universal TV,TNT Séries,Paramount Network,Discovery,ID,Lifetime,MTV,Multishow",
        "Variedades" to "Globo,SBT,Record,Band,RedeTV,TV Brasil,TV Cultura,Rede Amazônica,TV Norte,Record News,TV Diário,Canal Gov,TV Câmara,TV Senado,GNT,Viva,Mais na Tela,Discovery Home & Health,TLC,Food Network,E!,FashionTV,Travel Box Brazil,Animal Planet,History,National Geographic,HGTV,Discovery Channel",
        "Tradicionais" to "ESPN,SporTV,SporTV+,BandSports,TNT Sports,Combate,Nosso Futebol,Xsports",
        "Premiere" to "Premiere",
        "Streaming" to "CazéTV,Cazé TV,Canal GOAT,GOAT,ge TV,NSports,SportyNet,OneFootball,FIFA+,Romário TV,UEFA.tv,Red Bull TV,Amazon Prime Video,Prime Video,Disney+,HBO Max,DAZN,Paramount+,Netflix,UFC Fight Pass,TrillerTV,Apple TV+",
        "Lutas" to "UFC,WWE,AEW,Boxe,Glory Kickboxing,ONE Championship",
    )
    val ESPORTES = listOf("Tradicionais", "Premiere", "Streaming", "Lutas")

    private fun limpar(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").lowercase()
        .replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|\\b(fhd|uhd|hd|sd|4k|h265)\\b|[²³*|]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private val entradas: List<Pair<String, String>> =
        grupos.flatMap { (g, nomes) -> nomes.split(",").map { limpar(it) to g } }

    /** Vale o nome mais específico: "TNT Sports" não cai em "TNT". */
    fun gruposDe(nome: String): Set<String> {
        val n = limpar(nome)
        val achados = entradas.filter { (e, _) -> n == e || n.startsWith("$e ") }
        val maior = achados.maxOfOrNull { it.first.length } ?: return emptySet()
        return achados.filter { it.first.length == maior }.map { it.second }.toSet()
    }
}
