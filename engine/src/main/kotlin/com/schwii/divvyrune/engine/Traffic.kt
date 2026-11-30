package com.schwii.divvyrune.engine

/** Marble [id] moved from node [from] to node [to]. */
class Hop(val id: Int, val from: Int, val to: Int)

/** What happened on one tick, as the sound hears it. Today's [Sim] and the experimental [StackSim] both give it. */
interface Traffic {
    val tick: Int
    /** Marbles that moved from one node to the next this tick (marbles appearing from an input included). */
    val hops: List<Hop>
    /** Marbles leaving the build this tick; [Ghost.item] is null for one that went straight from an input. */
    val ghosts: List<Ghost>
    /** Nodes whose marble wanted to move on but couldn't, each with that marble (-1 for an input's held marble). */
    val held: List<Pair<Int, Int>>
}
