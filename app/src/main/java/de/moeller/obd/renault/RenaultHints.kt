package de.moeller.obd.renault

/**
 * Hinweise zu Fehlercodes, die beim Renault Trafic III mit 1.6 dCi (R9M) häufig auftreten.
 * Bewusst allgemein gehalten: typische Schwachstellen, keine Garantie für die Ursache im Einzelfall.
 */
object RenaultHints {
    private val hints = mapOf(
        "P0400" to "Beim 1.6 dCi (R9M) verkoken AGR-Ventil und AGR-Kanäle häufig, vor allem bei viel Kurzstrecke.",
        "P0401" to "Beim 1.6 dCi (R9M) häufig: verkoktes AGR-Ventil. Oft hilft Reinigen, sonst Austausch des Ventils.",
        "P0402" to "Beim 1.6 dCi (R9M) hängt das AGR-Ventil gelegentlich offen (Verkokung), dann auch Leistungsmangel und Ruß.",
        "P0403" to "Stecker am AGR-Ventil des R9M auf Korrosion und festen Sitz prüfen.",
        "P0299" to "Der 125/145-PS-R9M ist ein Twin-Turbo: Unterdruckschläuche, Unterdruckdosen und Regelklappe zwischen den Ladern prüfen, ebenso Ladeluftschläuche auf Risse.",
        "P0234" to "Beim Twin-Turbo-R9M: Regelklappe/Unterdrucksteller und Ladedrucksensor prüfen.",
        "P2263" to "Beim Twin-Turbo-R9M: Ladeluftstrecke abdrücken, Unterdrucksystem der Turbo-Steller prüfen.",
        "P2463" to "Trafic mit viel Kurzstrecke: Partikelfilter kann sich nicht freibrennen. Längere Autobahnfahrt (20–30 min, ca. 2500–3000 1/min) oder Werkstatt-Regeneration.",
        "P242F" to "Aschebeladung lässt sich nicht wegbrennen: Partikelfilter tauschen oder professionell reinigen lassen. Nur Low-SAPS-Öl nach Renault-Norm (RN0720) verwenden.",
        "P2452" to "Differenzdrucksensor des Partikelfilters sitzt beim Trafic in der Nähe des DPF; Schläuche reißen oder rutschen ab.",
        "P2453" to "Häufig beim Trafic: Druckschläuche zum Differenzdrucksensor porös, vertauscht oder abgerutscht.",
        "P0380" to "Glühkerzen beim R9M vorsichtig wechseln (festgebrannt möglich, ggf. vorher warmfahren und einweichen).",
        "P0087" to "Kraftstofffilter beim Trafic regelmäßig wechseln; Luft im System nach Filterwechsel per Handpumpe entlüften.",
        "P0101" to "Luftmassenmesser und Ansaugschlauch prüfen; beim Trafic auch Ladeluftschläuche auf Risse kontrollieren.",
        "P0670" to "Glühzeitsteuergerät und Stecker auf Korrosion prüfen.",
        "P0562" to "Beim Trafic mit Start-Stopp: Batterie (AGM/EFB) auf Alter und Ladezustand prüfen, nach Tausch neu anlernen lassen."
    )

    fun forCode(code: String): String? = hints[code.take(5).uppercase()]
}
