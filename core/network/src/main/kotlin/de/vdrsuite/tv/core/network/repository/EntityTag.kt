package de.vdrsuite.tv.core.network.repository

/** Strong, single HTTP entity tag. Never manufacture a server revision. */
internal fun String.isStrongEntityTag(): Boolean =
    length >= 2 && first() == '"' && last() == '"' &&
        substring(1, length - 1).all { it.code == 0x21 || it.code in 0x23..0x7e || it.code in 0x80..0xff }
