package com.bspblueprint.aihelper.web

/** A company or index: its [symbol] on the NSE, which is also its name in Screener.in's addresses, and its symbol at [yahoo]. */
data class Company(val symbol: String, val name: String, val yahoo: String = "$symbol.NS") { val index get() = yahoo.startsWith("^") }

/**
 * The companies people ask about most, by the names they say. It is needed to know that "ITC current price" is about a share at all. A company that isn't
 * here is still found when "share" or "stock" is said, by Yahoo's search. To add one: its NSE symbol, the name to show, then other names in small letters.
 */
object Companies {
    private const val LIST = """
NIFTY|NIFTY 50|nifty fifty,nifty
BANKNIFTY|NIFTY Bank|bank nifty,banknifty
RELIANCE|Reliance Industries|reliance,ril
TCS|TCS|tata consultancy services,tata consultancy
HDFCBANK|HDFC Bank|hdfc
ICICIBANK|ICICI Bank|icici
INFY|Infosys|
SBIN|State Bank of India|sbi,state bank,sbi bank
BHARTIARTL|Bharti Airtel|airtel
ITC|ITC|itc limited
ITCHOTELS|ITC Hotels|itc hotel
HINDUNILVR|Hindustan Unilever|hul,hindustan uniliver
LT|Larsen & Toubro|larsen and toubro,l&t,l and t,larsen
LTTS|L&T Technology Services|l and t technology
LTF|L&T Finance|l and t finance
KOTAKBANK|Kotak Mahindra Bank|kotak bank,kotak mahindra,kotak
AXISBANK|Axis Bank|
INDUSINDBK|IndusInd Bank|indusind
YESBANK|Yes Bank|
IDFCFIRSTB|IDFC First Bank|idfc first,idfc bank,idfc
FEDERALBNK|Federal Bank|
BANDHANBNK|Bandhan Bank|
RBLBANK|RBL Bank|rbl
AUBANK|AU Small Finance Bank|au bank
SOUTHBANK|South Indian Bank|south india bank
KTKBANK|Karnataka Bank|
TMB|Tamilnad Mercantile Bank|tamilnadu mercantile bank,tamil nadu mercantile bank,tamilnad mercantile
CUB|City Union Bank|
KARURVYSYA|Karur Vysya Bank|kvb,karur vysya
PNB|Punjab National Bank|pnb bank
BANKBARODA|Bank of Baroda|
CANBK|Canara Bank|
UNIONBANK|Union Bank of India|union bank
INDIANB|Indian Bank|
IOB|Indian Overseas Bank|
BANKINDIA|Bank of India|
CENTRALBK|Central Bank of India|
MAHABANK|Bank of Maharashtra|
UCOBANK|UCO Bank|
IDBI|IDBI Bank|
SBICARD|SBI Cards|sbi card
SBILIFE|SBI Life Insurance|sbi life
HDFCLIFE|HDFC Life Insurance|hdfc life
HDFCAMC|HDFC AMC|hdfc asset management
HDBFS|HDB Financial Services|hdb financial
ICICIPRULI|ICICI Prudential Life|icici prudential
ICICIGI|ICICI Lombard|
LICI|LIC|life insurance corporation of india,life insurance corporation,lic of india
LICHSGFIN|LIC Housing Finance|lic housing
BAJFINANCE|Bajaj Finance|
BAJAJFINSV|Bajaj Finserv|
BAJAJ-AUTO|Bajaj Auto|
BAJAJHFL|Bajaj Housing Finance|bajaj housing
BAJAJHLDNG|Bajaj Holdings|
CHOLAFIN|Cholamandalam Investment|cholamandalam finance,cholamandalam,chola finance
SHRIRAMFIN|Shriram Finance|
MUTHOOTFIN|Muthoot Finance|muthoot
MANAPPURAM|Manappuram Finance|manappuram
SUNDARMFIN|Sundaram Finance|
JIOFIN|Jio Financial Services|jio financial,jio finance
PFC|Power Finance Corporation|power finance
RECLTD|REC|rec limited,rural electrification corporation
IRFC|IRFC|indian railway finance corporation
IREDA|IREDA|
HUDCO|HUDCO|
TMPV|Tata Motors Passenger Vehicles|tata motors passenger vehicle,tata motors passenger,tata motors pv,tata passenger vehicles,tata passenger vehicle,tata private vehicles,tata private vehicle,tata motors private vehicles
TMCV|Tata Motors (commercial vehicles)|tata motors commercial vehicles,tata motors commercial vehicle,tata motors commercial,tata motors cv,tata commercial vehicles,tata commercial vehicle
TATASTEEL|Tata Steel|
TATAPOWER|Tata Power|
TATACONSUM|Tata Consumer Products|tata consumer
TATACHEM|Tata Chemicals|tata chemical
TATAELXSI|Tata Elxsi|tata elexi,tata alexi
TATATECH|Tata Technologies|tata tech
TATACOMM|Tata Communications|
TATACAP|Tata Capital|
TATAINVEST|Tata Investment Corporation|tata investment
TITAN|Titan|titan company
TRENT|Trent|
VOLTAS|Voltas|
INDHOTEL|Indian Hotels|
MARUTI|Maruti Suzuki|maruti
M&M|Mahindra & Mahindra|mahindra and mahindra,m and m,mahindra
TECHM|Tech Mahindra|
HYUNDAI|Hyundai Motor India|hyundai
EICHERMOT|Eicher Motors|eicher
HEROMOTOCO|Hero MotoCorp|hero motor corp,hero motocop
TVSMOTOR|TVS Motor|tvs motors,tvs
ASHOKLEY|Ashok Leyland|
ESCORTS|Escorts Kubota|
MRF|MRF|
APOLLOTYRE|Apollo Tyres|apollo tyre
BOSCHLTD|Bosch|
MOTHERSON|Samvardhana Motherson|motherson sumi,motherson
BHARATFORG|Bharat Forge|
SONACOMS|Sona BLW|sona comstar
EXIDEIND|Exide Industries|exide
ARE&M|Amara Raja Energy|amara raja batteries,amara raja,amararaja
OLAELEC|Ola Electric|
ATHERENERG|Ather Energy|ather
WIPRO|Wipro|
HCLTECH|HCL Technologies|hcl tech,hcl
LTIM|LTIMindtree|lti mindtree,mindtree
PERSISTENT|Persistent Systems|persistent
COFORGE|Coforge|
MPHASIS|Mphasis|
OFSS|Oracle Financial Services|
KPITTECH|KPIT Technologies|kpit
CYIENT|Cyient|
ZENSARTECH|Zensar Technologies|zensar
NAUKRI|Info Edge|naukri
SUNPHARMA|Sun Pharma|sun pharmaceutical,sun pharmaceuticals
CIPLA|Cipla|
DRREDDY|Dr. Reddy's|dr reddy's,dr reddys,dr reddy,doctor reddy
DIVISLAB|Divi's Laboratories|divi's lab,divis lab,divis labs,divis laboratories
LUPIN|Lupin|
AUROPHARMA|Aurobindo Pharma|
TORNTPHARM|Torrent Pharma|
ZYDUSLIFE|Zydus Lifesciences|zydus
BIOCON|Biocon|
GLENMARK|Glenmark|
MANKIND|Mankind Pharma|
ALKEM|Alkem Laboratories|alkem
APOLLOHOSP|Apollo Hospitals|apollo hospital
MAXHEALTH|Max Healthcare|
FORTIS|Fortis Healthcare|fortis
NESTLEIND|Nestle India|nestle
BRITANNIA|Britannia|
DABUR|Dabur|
MARICO|Marico|
COLPAL|Colgate-Palmolive India|colgate palmolive,colgate
GODREJCP|Godrej Consumer Products|godrej consumer
GODREJPROP|Godrej Properties|
VBL|Varun Beverages|
UNITDSPR|United Spirits|
UBL|United Breweries|
JUBLFOOD|Jubilant FoodWorks|jubilant food
ASIANPAINT|Asian Paints|asian paint
BERGEPAINT|Berger Paints|berger paint
PIDILITIND|Pidilite Industries|pidilite
ULTRACEMCO|UltraTech Cement|ultratech,ultra tech cement
AMBUJACEM|Ambuja Cements|ambuja cement,ambuja
ACC|ACC|acc cement
SHREECEM|Shree Cement|
RAMCOCEM|Ramco Cements|ramco cement
DALBHARAT|Dalmia Bharat|
INDIACEM|India Cements|india cement
GRASIM|Grasim Industries|grasim
JSWSTEEL|JSW Steel|
JSWENERGY|JSW Energy|
JINDALSTEL|Jindal Steel|jindal steel and power
SAIL|SAIL|steel authority of india
HINDALCO|Hindalco|
VEDL|Vedanta|
HINDZINC|Hindustan Zinc|
HINDCOPPER|Hindustan Copper|
NATIONALUM|National Aluminium|nalco
NMDC|NMDC|
COALINDIA|Coal India|
ONGC|ONGC|oil and natural gas corporation
OIL|Oil India|
IOC|Indian Oil|indian oil corporation,iocl
BPCL|BPCL|bharat petroleum
HINDPETRO|Hindustan Petroleum|hpcl
CHENNPETRO|Chennai Petroleum|cpcl
GAIL|GAIL|gail india
PETRONET|Petronet LNG|petronet
IGL|Indraprastha Gas|
MGL|Mahanagar Gas|
NTPC|NTPC|
NTPCGREEN|NTPC Green Energy|ntpc green
POWERGRID|Power Grid|power grid corporation,powergrid
NHPC|NHPC|
SJVN|SJVN|
NLCINDIA|NLC India|neyveli lignite,nlc
TORNTPOWER|Torrent Power|
ADANIENT|Adani Enterprises|adani enterprise
ADANIPORTS|Adani Ports|adani port
ADANIGREEN|Adani Green Energy|adani green
ADANIPOWER|Adani Power|
ADANIENSOL|Adani Energy Solutions|adani energy
ATGL|Adani Total Gas|adani gas
AWL|AWL Agri Business|adani wilmar
SUZLON|Suzlon Energy|suzlon
INOXWIND|Inox Wind|
WAAREEENER|Waaree Energies|waaree
PREMIERENE|Premier Energies|
RPOWER|Reliance Power|
RELINFRA|Reliance Infrastructure|reliance infra
HAL|Hindustan Aeronautics|hal
BEL|Bharat Electronics|bel
BDL|Bharat Dynamics|
BHEL|BHEL|bharat heavy electricals
BEML|BEML|
MAZDOCK|Mazagon Dock|mazagon dock shipbuilders
COCHINSHIP|Cochin Shipyard|
GRSE|Garden Reach Shipbuilders|
DATAPATTNS|Data Patterns|
SIEMENS|Siemens|siemens india
ABB|ABB India|abb
CGPOWER|CG Power|
POLYCAB|Polycab|
KEI|KEI Industries|
HAVELLS|Havells|
CROMPTON|Crompton Greaves Consumer|crompton greaves,crompton
DIXON|Dixon Technologies|dixon
KAYNES|Kaynes Technology|kaynes
SYRMA|Syrma SGS|syrma
AMBER|Amber Enterprises|
LGEINDIA|LG Electronics India|lg electronics
BLUESTARCO|Blue Star|
WHIRLPOOL|Whirlpool of India|whirlpool india
CUMMINSIND|Cummins India|cummins
THERMAX|Thermax|
RVNL|RVNL|rail vikas nigam
IRCON|IRCON|ircon international
IRCTC|IRCTC|
RAILTEL|RailTel|
RITES|RITES|
TITAGARH|Titagarh Rail|titagarh
CONCOR|Container Corporation|concor
NBCC|NBCC|
DLF|DLF|
LODHA|Lodha Developers|macrotech,lodha
OBEROIRLTY|Oberoi Realty|
PRESTIGE|Prestige Estates|
BRIGADE|Brigade Enterprises|
GMRAIRPORT|GMR Airports|gmr
INDIGO|InterGlobe Aviation|indigo airlines,indigo,interglobe
SPICEJET|SpiceJet|
DELHIVERY|Delhivery|
ETERNAL|Eternal (Zomato)|zomato,eternal
SWIGGY|Swiggy|
PAYTM|Paytm|one97 communications,one 97
NYKAA|Nykaa|fsn e-commerce
POLICYBZR|PB Fintech|policybazaar,policy bazaar
GROWW|Groww|billionbrains
LENSKART|Lenskart|
DMART|DMart|avenue supermarts,d mart,d-mart
IDEA|Vodafone Idea|vodafone,vi
INDUSTOWER|Indus Towers|indus tower
HFCL|HFCL|
TEJASNET|Tejas Networks|tejas network
ITI|ITI Limited|
SRF|SRF|
UPL|UPL|
PIIND|PI Industries|
COROMANDEL|Coromandel International|coromandel
DEEPAKNTR|Deepak Nitrite|
PAGEIND|Page Industries|
RAYMOND|Raymond|
KALYANKJIL|Kalyan Jewellers|kalyan jeweller
BSE|BSE Limited|
MCX|MCX|multi commodity exchange
CDSL|CDSL|
CAMS|CAMS|
ANGELONE|Angel One|
IEX|Indian Energy Exchange|
SUNTV|Sun TV|sun tv network
PVRINOX|PVR Inox|pvr
SUPREMEIND|Supreme Industries|
ASTRAL|Astral|
KNRCON|KNR Constructions|
"""

    /** Names that hold a company's name without being one. */
    private val others = listOf("reserve bank of india", "world bank")

    private val all: List<Company> = LIST.trim().lines().map { it.split('|') }.map { (s, n) -> Company(s, n, when (s) { "NIFTY" -> "^NSEI"; "BANKNIFTY" -> "^NSEBANK"; else -> "$s.NS" }) }

    /** Since late 2025 "Tata Motors" is two companies on the exchange: cars, and trucks and buses. Someone who says only "Tata Motors" gets both. */
    private val both = listOf("tata motors", "tata motor", "tatamotors")

    private val said: Map<String, List<Company>> = HashMap<String, List<Company>>().apply {
        LIST.trim().lines().forEachIndexed { i, l -> val (s, n, more) = l.split('|'); (listOf(s, n) + more.split(',')).map(::plain).filter { it.isNotEmpty() }.forEach { putIfAbsent(it, listOf(all[i])) } }
        both.forEach { put(it, listOf(all.first { c -> c.symbol == "TMPV" }, all.first { c -> c.symbol == "TMCV" })) }
        others.forEach { put(it, emptyList()) }
        // a word of its own in many questions
        remove("oil"); remove("vi"); remove("lt"); remove("idea"); remove("prestige"); remove("force"); remove("amber"); remove("bse"); remove("persistent")
    }
    private val most = said.keys.maxOf { it.count { c -> c == ' ' } } + 1

    internal fun plain(s: String) = s.lowercase().replace('’', '\'').replace(Regex("\\s+"), " ").trim()

    /** [name] as it stands in the question, and where. */
    class Mention(val name: String, val of: List<Company>, val at: IntRange)

    private val word = Regex("[\\p{L}\\p{N}&]+(?:[.'’-][\\p{L}\\p{N}&]+)*")

    /** The companies named in [q], in their order. The longest name wins: "ITC Hotels" isn't ITC. */
    fun inside(q: String): List<Mention> {
        val words = word.findAll(q).toList(); val out = mutableListOf<Mention>()
        var i = 0
        while (i < words.size) {
            var used = 1
            for (n in minOf(most, words.size - i) downTo 1) {
                val range = words[i].range.first..words[i + n - 1].range.last
                val key = plain(q.substring(range)); val whose = key.removeSuffix("'s")
                val found = said[key] ?: said[whose] ?: continue
                if (found.isNotEmpty()) out += Mention(q.substring(range).let { if (said[key] == null) it.dropLast(2) else it }, found, range)
                used = n; break
            }
            i += used
        }
        return out
    }

    /** What [name] means: one company, two for "Tata Motors", or nothing when it isn't in the list. */
    fun of(name: String): List<Company> = said[plain(name)].orEmpty()
}
