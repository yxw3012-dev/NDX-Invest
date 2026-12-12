package com.ndxinvest.yjb.buy

import kotlinx.serialization.json.*
import java.time.LocalDate

/** All funds currently share the same verified CN/US calendar. */
object BundledBuyCalendar {
    private fun read(name:String):JsonObject {
        val stream=javaClass.getResourceAsStream("/calendars/$name")
            ?:throw BuyFailure(BuyProblem.CALENDAR_UNAVAILABLE)
        return stream.bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
    }

    private val profiles by lazy {
        listOf(read("fund-270042-2026.json"),read("shared-cn-us-2027.json"))
    }

    internal fun combine(code:String, profiles:List<JsonObject>):BuyCalendar {
        val open=mutableSetOf<LocalDate>()
        val closed=mutableSetOf<LocalDate>()
        var start:LocalDate?=null
        var end:LocalDate?=null
        for(profile in profiles) {
            val from=LocalDate.parse(profile.getValue("coverageStart").jsonPrimitive.content)
            val to=LocalDate.parse(profile.getValue("coverageEnd").jsonPrimitive.content)
            require(from<=to)
            fun dates(key:String)=profile.getValue(key).jsonArray.map {
                LocalDate.parse(it.jsonPrimitive.content).also { day->require(day in from..to) }
            }
            val days=dates("openDates")
            when(profile.getValue("authority").jsonPrimitive.content) {
                "FUND_OFFICIAL" -> {
                    require(days.isNotEmpty() && days.distinct().size==days.size)
                    require(end==null || from==end.plusDays(1))
                    if(start==null) start=from
                    end=to
                    open.addAll(days)
                }
                "MARKET_OFFICIAL_PARTIAL" -> {
                    require(days.isEmpty())
                    closed.addAll(dates("closedDates"))
                }
                else -> throw BuyFailure(BuyProblem.CALENDAR_UNAVAILABLE)
            }
        }
        require(open.none { it in closed })
        val first=requireNotNull(start)
        val last=requireNotNull(end)
        val years=if(first.year==last.year) first.year.toString() else "${first.year}-${last.year}"
        return BuyCalendar(code,first,last,open,"shared-cn-us-$years",closed)
    }

    private val shared by lazy { combine("shared",profiles) }
    fun forCode(code:String):BuyCalendar=shared.forFund(code)

    fun notice(today:LocalDate):String? {
        val end=shared.coverageEnd
        return when {
            today>end -> "交易日历已到期，未核验日期暂停自动记账。请更新日历。"
            today>=end.minusDays(30) -> "交易日历已核验至 $end，之后的交易需等待日历更新。"
            else -> null
        }
    }
}
