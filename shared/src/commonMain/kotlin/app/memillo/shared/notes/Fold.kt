// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

package app.memillo.shared.notes

// Kotlin has no Unicode normalization that every platform shares. Each group here is a letter and the
// ones to find with it: Latin, Greek and Cyrillic, made from Unicode's own table.
private const val GROUPS =
    ";; " +
    "`` " +
    "aàáâãäåāăąǎǟǡǻȁȃȧḁạảấầẩẫậắằẳẵặ " +
    "bḃḅḇ " +
    "cçćĉċčḉ " +
    "dďḋḍḏḑḓ " +
    "eèéêëēĕėęěȅȇȩḕḗḙḛḝẹẻẽếềểễệ " +
    "fḟ " +
    "gĝğġģǧǵḡ " +
    "hĥȟḣḥḧḩḫẖ " +
    "iìíîïĩīĭįǐȉȋḭḯỉị " +
    "jĵǰ " +
    "kķǩḱḳḵ " +
    "lĺļľḷḹḻḽ " +
    "mḿṁṃ " +
    "nñńņňǹṅṇṉṋ " +
    "oòóôõöōŏőơǒǫǭȍȏȫȭȯȱṍṏṑṓọỏốồổỗộớờởỡợ " +
    "pṕṗ " +
    "rŕŗřȑȓṙṛṝṟ " +
    "sśŝşšșṡṣṥṧṩ " +
    "tţťțṫṭṯṱẗ " +
    "uùúûüũūŭůűųưǔǖǘǚǜȕȗṳṵṷṹṻụủứừửữự " +
    "vṽṿ " +
    "wŵẁẃẅẇẉẘ " +
    "xẋẍ " +
    "yýÿŷȳẏẙỳỵỷỹ " +
    "zźżžẑẓẕ " +
    "¨΅῁῭΅ " +
    "´´ " +
    "·· " +
    "æǣǽ " +
    "øǿ " +
    "ſẛ " +
    "ʒǯ " +
    "ʹʹ " +
    "αάἀἁἂἃἄἅἆἇὰάᾀᾁᾂᾃᾄᾅᾆᾇᾰᾱᾲᾳᾴᾶᾷ " +
    "εέἐἑἒἓἔἕὲέ " +
    "ηήἠἡἢἣἤἥἦἧὴήᾐᾑᾒᾓᾔᾕᾖᾗῂῃῄῆῇ " +
    "ιίΐϊἰἱἲἳἴἵἶἷὶίιῐῑῒΐῖῗ " +
    "οόὀὁὂὃὄὅὸό " +
    "ρῤῥ " +
    "υύϋΰὐὑὒὓὔὕὖὗὺύῠῡῢΰῦῧ " +
    "ωώὠὡὢὣὤὥὦὧὼώᾠᾡᾢᾣᾤᾥᾦᾧῲῳῴῶῷ " +
    "ϒϓϔ " +
    "аӑӓ " +
    "гѓ " +
    "еѐёӗ " +
    "жӂӝ " +
    "зӟ " +
    "иѝйӣӥ " +
    "кќ " +
    "оӧ " +
    "уўӯӱӳ " +
    "чӵ " +
    "ыӹ " +
    "эӭ " +
    "ії " +
    "ѵѷ " +
    "әӛ " +
    "өӫ " +
    "᾿῍῎῏ " +
    "῾῝῞῟ "

private val plain: Map<Char, Char> = GROUPS.split(' ').filter { it != "" }.flatMap { g -> g.drop(1).map { it to g[0] } }.toMap()

/** Text to search in, without case and accents. */
internal fun fold(text: String): String {
    val low = text.lowercase()
    if (low.all { it < '\u00c0' }) return low
    return buildString(low.length) {
        for (c in low) if (c !in '\u0300'..'\u036f') append(plain[c] ?: c)
    }
}

/** The words of a search. */
internal fun words(query: String): List<String> = fold(query).split(' ', '\t', '\n').filter { it != "" }
