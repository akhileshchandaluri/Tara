package dev.tara.engine

/** Prints the instructions for working inside an app, for trying them out. Not part of the tests. */
object Told { @JvmStatic fun main(a: Array<String>) { println(Brain(Phone.reader).work(Brain.Turn("x", "App", emptyList(), sight = Brain.Sight.LENS, seats = a.isNotEmpty())).joinToString("\n-----\n") { it.text }) } }
