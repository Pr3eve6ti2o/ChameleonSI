package com.bawa.wallet.ui
/** REDO C7 three-state honesty (A6 §8/A16 §4/A18 X12). Silence only when
 * complete; loading = skeleton/quiet Updating; incomplete settled =
 * ≥ figure + neutral line + Details naming chains. No badge word. */
object CoverageHonestyPolicy {
    enum class State { LOADING, COMPLETE, INCOMPLETE, FAILED_EMPTY }
    fun state(loading:Boolean, complete:Boolean, hasData:Boolean):State=when{
        complete->State.COMPLETE; loading&&!hasData->State.LOADING
        !hasData->State.FAILED_EMPTY; else->State.INCOMPLETE }
    // Owner 2026-12-27: no Partial/Unavailable/Not checked visual.
    // Loading… only while loading; settled states omit the quiet
    // line and carry facts behind Details / — / No price.
    fun figurePrefix(state:State):String=""
    fun quietLine(state:State):String?=when(state){
        State.LOADING->"Loading…"; else->null }
    fun isAmbientNarration(text:String):Boolean{
        val t=text.lowercase()
        return listOf("still checking","can't check","networks checked so far",
            "couldn't load ","checking delegations","loading validators").any{t.contains(it)} }
    fun spokenTotal(figure:String,state:State):String=figure
}
