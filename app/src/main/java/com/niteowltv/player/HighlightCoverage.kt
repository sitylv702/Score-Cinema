package com.niteowltv.player

/** Publisher identities checked against their official channel feeds; public links only. */
internal object HighlightCoverage {
    val publishers=listOf(
        VideoSource("NFL","NFL on FOX","UCvQrivswRDGK0lZ_AcUHp8g"),
        VideoSource("Broadcasters","CBS Sports","UCja8sZ2T4ylIqjggA1Zuukg"),
        VideoSource("NFL","NFL on NBC","UCXn8eue3paGXJyI5UDQIyWg"),
        VideoSource("Broadcasters","ESPN","UCiWLfSweyRNmLpgEHekhoAg"),
        VideoSource("NBA","NBA on NBC","UCFw3-5NBx1XJTaF0TPcK8iQ"),
        VideoSource("NBA","NBA on ESPN","UCVSSpcmZD2PwPBqb8yKQKBA"),
        VideoSource("NHL","SPORTSNET","UCVhibwHk4WKw4leUt6JfRLg"),
        VideoSource("MLB","MLBonFOX","UCqZpfPdpFoEP-CQgVZuoHNQ"),
        VideoSource("NCAA","CFB ON FOX","UCpwix-O6ceqMgdxhqIynzFA"),
        VideoSource("NCAA","CBS Sports College Football","UCLzocFrP98gfI5W2LD7Ux-w"),
        VideoSource("Soccer","Premier League","UCG5qGWdu8nIRZqJ_GgDwQ-w"),
        VideoSource("Soccer","UEFA","UCyGa1YEx9ST66rYrJTGIKOw"),
        VideoSource("Soccer","Bundesliga","UC6UL29enLNe4mqwTfAyeNuw"),
        VideoSource("Soccer","LALIGA","UCTv-XvfzLX3i4IGWAm4sbmA"),
        VideoSource("Soccer","Serie A","UCBJeMCIeLQos7wacox4hmLQ"),
        VideoSource("Soccer","Ligue 1 McDonald's 🇬🇧","UCQsH5XtIc9hONE1BQjucM0g"),
        VideoSource("Soccer","CBS Sports Golazo","UCET00YnetHT7tOpu12v8jxg"),
        VideoSource("Soccer","FIFA","UCpcTrCXblq78GZrTUTLWeBw"),
        VideoSource("Soccer","FOX Soccer","UCooTLkxcpnTNx6vfOovfBFA"),
        VideoSource("Boxing","DAZN Boxing","UCurvRE5fGcdUgCYWgh-BDsg"),
        VideoSource("Boxing","Premier Boxing Champions","UCWXYAGB9SadlL6p5Bb66wWw"),
        VideoSource("Boxing","Golden Boy Boxing","UC518BHmSjZ2R1UanxO9nHmg"),
        VideoSource("Boxing","Frank Warren's Queensberry Promotions","UCP3MOjimNiqqkhBcuXzO0RA"),
        VideoSource("MMA","PFL MMA","UCPrONRG9hO1f-OrxW-WH-xg"),
        VideoSource("MMA","ONE Championship","UCiormkBf3jm6mfb7k0yPbKA"),
        VideoSource("BKFC","Bare Knuckle Fighting Championship","UCEeMsInLdrUbIkbEcNm7g-A"),
        VideoSource("Wrestling","WWE","UCJ5v_MCY6GNUBTO8-D3XoAg"),
        VideoSource("Wrestling","All Elite Wrestling","UCFN4JkGP_bVhAdBsoV9xftA"),
        VideoSource("Wrestling","TNA Wrestling","UCOp8wkVqdrWbFYHjDv946QQ"),
        VideoSource("Wrestling","NEW JAPAN PRO-WRESTLING","UC1lgJkpCx_0SMzsvrTCdxPw"),
        VideoSource("Boxing", "Sky Sports Boxing", "UC_JQGBtA7P0RwkRxd7xpJcA"),
        VideoSource("Golf", "LPGA", "UCWZbPo5_riXyCFDyaMl2yRA"),
        VideoSource("Golf", "PGA Tour", "UCKwGZZMrhNYKzucCtTPY2Nw"),
        VideoSource("MLB", "MLB Network", "UCnfdlSStduhKXE9Qp9-edsA"),
        VideoSource("MMA", "RIZIN FIGHTING FEDERATION Official", "UCZZ0UGjWsRdM8_5bsqtxYaQ"),
        VideoSource("Motorsports", "FORMULA 1", "UCB_qr75-ydFVKSF9Dmo6izg"),
        VideoSource("Motorsports", "NASCAR", "UCuN9hYw2RpoAW8rZ3VK3isA"),
        VideoSource("NCAA", "ACC Digital Network", "UC0hy7TcR1gGD8nQBqrF2FaA"),
        VideoSource("NCAA", "Big 12 Conference", "UCLnfOCTbfqMy_3ah8OmTHEQ"),
        VideoSource("NCAA", "FOX College Hoops", "UCof87GfHWnB9ycCDuzCPclQ"),
        VideoSource("NCAA", "SEC", "UC60q_WUDde_NK-ze3frvtiA"),
        VideoSource("NFL", "NFL on CBS", "UC7ZUfHFsuQcW7BkTHnXJtqw"),
        VideoSource("Tennis", "ATP Tour", "UCY_5h5zaSwN7Or4kIJDYNXA"),
        VideoSource("Tennis", "WTA", "UCaBIVVpHjq6j3tSyxwTE-8Q"),
        VideoSource("Tennis", "Tennis TV", "UCbcxFkd6B9xUU54InHv4Tig"),
        VideoSource("UFC", "UFC FIGHT PASS", "UCPQDDlGe7lbgmEJ0ge7a_JA"),
        VideoSource("WNBA", "WNBA", "UCO9a_ryN_l7DIDS-VIt-zmw"),
        VideoSource("Wrestling", "WWE NXT", "UC9YHZGzVhgZJRhqYOoBQ_zA")
    )
    val teamPublishers=listOf(
        VideoSource("MLB", "Arizona Diamondbacks", "UCxeK534L7DDIwPFv_o9CZjw", "Arizona Diamondbacks"),
        VideoSource("MLB", "Athletics", "UCeiRABiGBQTzpuEYohN_I1Q", "Athletics"),
        VideoSource("MLB", "Atlanta Braves", "UCNWnkblY5_kmf4OQ9l0LgnA", "Atlanta Braves"),
        VideoSource("MLB", "Baltimore Orioles", "UC2jqf9lgDjMUtTow1Q4IKzg", "Baltimore Orioles"),
        VideoSource("MLB", "Boston Red Sox", "UCoLrny_Oky6BE206kOfTmiw", "Boston Red Sox"),
        VideoSource("MLB", "Chicago Cubs", "UCnU7B7B0U0t2vs-2HMLjgvg", "Chicago Cubs"),
        VideoSource("MLB", "Chicago White Sox", "UCve-Ci-M4CkBOmNi2LQdCRg", "Chicago White Sox"),
        VideoSource("MLB", "Cincinnati Reds", "UCENXPJrzbHXudxhURfk5NCg", "Cincinnati Reds"),
        VideoSource("MLB", "Cleveland Guardians", "UCpI50OSBxxalmRZRq4gtRDw", "Cleveland Guardians"),
        VideoSource("MLB", "Colorado Rockies", "UCBci3py0IfkjkjPKDE-B6Bw", "Colorado Rockies"),
        VideoSource("MLB", "Detroit Tigers", "UCKKG465DFaJ3Yp-jQHA3jhw", "Detroit Tigers"),
        VideoSource("MLB", "Houston Astros", "UC3RPfeyaEIPosC4eIcNr4Gw", "Houston Astros"),
        VideoSource("MLB", "Kansas City Royals", "UCvA2SgPVi3Hw6n_WER0VrcQ", "Kansas City Royals"),
        VideoSource("MLB", "Los Angeles Angels", "UCS7H_WWPj5_qfD-zoUzuX2A", "Los Angeles Angels"),
        VideoSource("MLB", "Los Angeles Dodgers", "UC05cNJvMKzDLRPo59X2Xx7g", "Los Angeles Dodgers"),
        VideoSource("MLB", "Miami Marlins", "UC1Gh_pQ7l41tyBn2HeJ1k-A", "Miami Marlins"),
        VideoSource("MLB", "Milwaukee Brewers", "UCybiT6P8jSv7gIxC4cHXl2Q", "Milwaukee Brewers"),
        VideoSource("MLB", "Minnesota Twins", "UCkXEh3jSl4oB1mQqjIePfTg", "Minnesota Twins"),
        VideoSource("MLB", "New York Mets", "UCgIMbGazP0uBDy9JVCqBUaA", "New York Mets"),
        VideoSource("MLB", "New York Yankees", "UCmAQ_4ELJodnKuNqviK86Dg", "New York Yankees"),
        VideoSource("MLB", "Philadelphia Phillies", "UCWkTX0S0Ii5pT2aRVz7Zctw", "Philadelphia Phillies"),
        VideoSource("MLB", "Pittsburgh Pirates", "UCmBaK2wdmP1LZ9gLkkHiM4Q", "Pittsburgh Pirates"),
        VideoSource("MLB", "San Diego Padres", "UCdhukF6o5_ENjbf_9oNGXNQ", "San Diego Padres"),
        VideoSource("MLB", "San Francisco Giants", "UCpXMHgjrpnynDSV5mXpqImw", "San Francisco Giants"),
        VideoSource("MLB", "Seattle Mariners", "UCWWLs-O8JGYYcNea7AgumAA", "Seattle Mariners"),
        VideoSource("MLB", "St. Louis Cardinals", "UCwaMqLYzbyp2IbFgcF_s5Og", "St. Louis Cardinals"),
        VideoSource("MLB", "Tampa Bay Rays", "UCZaT7TplNF541ySP8SlHVGA", "Tampa Bay Rays"),
        VideoSource("MLB", "Texas Rangers", "UCZjXWMvOrhc91chSDPDUspA", "Texas Rangers"),
        VideoSource("MLB", "Toronto Blue Jays", "UCVPkZh_H6m_stW8hq-2-yNw", "Toronto Blue Jays"),
        VideoSource("MLB", "Washington Nationals", "UCUnB3WNX238eraj5IK3fFEw", "Washington Nationals"),
        VideoSource("NBA", "Atlanta Hawks", "UCpfcwELvR1wtcRJ0UxNXHYw", "Atlanta Hawks"),
        VideoSource("NBA", "Boston Celtics", "UCMfT9dr6xC_RIWoA9hI0meQ", "Boston Celtics"),
        VideoSource("NBA", "Brooklyn Nets", "UCTenKHt0h3VjdMvRWP6Lbvw", "Brooklyn Nets"),
        VideoSource("NBA", "Charlotte Hornets", "UCPhFI5lIFnSggz7HgY9UuuQ", "Charlotte Hornets"),
        VideoSource("NBA", "Chicago Bulls", "UCvZi1jVVZ2yq0k5kkjzmuGw", "Chicago Bulls"),
        VideoSource("NBA", "Cleveland Cavaliers", "UCOdS-I1sYkKWhtTjMUWP_TA", "Cleveland Cavaliers"),
        VideoSource("NBA", "Dallas Mavericks", "UCZywaCS_y9YOSSAC9z3dIeg", "Dallas Mavericks"),
        VideoSource("NBA", "Denver Nuggets", "UCl8hzdP5wVlhuzNG3WCJa1w", "Denver Nuggets"),
        VideoSource("NBA", "Detroit Pistons", "UCtcSBo9EzOtXHxiPhU6RN8A", "Detroit Pistons"),
        VideoSource("NBA", "Golden State Warriors", "UCeYc_OjHs3QNxIjti2whKzg", "Golden State Warriors"),
        VideoSource("NBA", "Houston Rockets", "UCVD7l69MVGFq_wzQvbk9HbQ", "Houston Rockets"),
        VideoSource("NBA", "Indiana Pacers", "UCUQDCnAwU-35cOo8WCzg6zA", "Indiana Pacers"),
        VideoSource("NBA", "LA Clippers", "UCoK6pw3iIVF9WAWnQd3hj-g", "LA Clippers"),
        VideoSource("NBA", "Los Angeles Lakers", "UC8CSt-oVqy8pUAoKSApTxQw", "Los Angeles Lakers"),
        VideoSource("NBA", "Memphis Grizzlies", "UCCK5EpWKYrAmILfaZThCV-Q", "Memphis Grizzlies"),
        VideoSource("NBA", "Miami Heat", "UC8bZbiKoPNRi3taABIaFeBw", "Miami Heat"),
        VideoSource("NBA", "Milwaukee Bucks", "UCRZDEVva3Z8h_Q0VetTgDUA", "Milwaukee Bucks"),
        VideoSource("NBA", "Minnesota Timberwolves", "UCXWDN5NKVFgnPt25CMh98Cg", "Minnesota Timberwolves"),
        VideoSource("NBA", "New Orleans Pelicans", "UCHvG7tf62PwI04ZRfoptRSw", "New Orleans Pelicans"),
        VideoSource("NBA", "New York Knicks", "UC0hb8f0OXHEzDrJDUq-YVVw", "New York Knicks"),
        VideoSource("NBA", "Oklahoma City Thunder", "UCpXdQhy6kb5CTD8hKlmOL3w", "Oklahoma City Thunder"),
        VideoSource("NBA", "Orlando Magic", "UCxHFH-yfbhUrsWY4prPx3oQ", "Orlando Magic"),
        VideoSource("NBA", "Philadelphia 76ers", "UC5qJUyng_ezl0TVjVJFqtfQ", "Philadelphia 76ers"),
        VideoSource("NBA", "Phoenix Suns", "UCLxlWVVHz2a8SdCfxzVXzQw", "Phoenix Suns"),
        VideoSource("NBA", "Portland Trail Blazers", "UCXk66yyzXo7-2M1BMqLhltQ", "Portland Trail Blazers"),
        VideoSource("NBA", "Sacramento Kings", "UCSgFigczGdNMilV1K23JgUQ", "Sacramento Kings"),
        VideoSource("NBA", "San Antonio Spurs", "UCEZHE-0CoHqeL1LGFa2EmQw", "San Antonio Spurs"),
        VideoSource("NBA", "Toronto Raptors", "UCYBFE432C2AmNRDGEXE4uVg", "Toronto Raptors"),
        VideoSource("NBA", "Utah Jazz", "UCv9iSdeI9IzWfV8yTDsMYWA", "Utah Jazz"),
        VideoSource("NBA", "Washington Wizards", "UChvzoBPvORuNGtHTMzjUsIQ", "Washington Wizards"),
        VideoSource("NFL", "Arizona Cardinals", "UCzNfiKcvNjLHljohEkO83Rg", "Arizona Cardinals"),
        VideoSource("NFL", "Atlanta Falcons", "UCzjCfV3LHyarKbdb-2ScGZg", "Atlanta Falcons"),
        VideoSource("NFL", "Baltimore Ravens", "UCbpj2JAUMb8G_oQQFPeGrhg", "Baltimore Ravens"),
        VideoSource("NFL", "Buffalo Bills", "UCcEvCxUe2Sm5W6MliEUv0vg", "Buffalo Bills"),
        VideoSource("NFL", "Carolina Panthers", "UC6vl4XAyO5mZLczhFC8MgpA", "Carolina Panthers"),
        VideoSource("NFL", "Chicago Bears", "UCP0Cdc6moLMyDJiO0s-yhbQ", "Chicago Bears"),
        VideoSource("NFL", "Cincinnati Bengals", "UCnQUpSnJ39KsjZKbT0CprHQ", "Cincinnati Bengals"),
        VideoSource("NFL", "Cleveland Browns", "UCQQQO7Kdo0cu9iEb19qOoYA", "Cleveland Browns"),
        VideoSource("NFL", "Dallas Cowboys", "UCC0BPKJxAyxjQoRTYbpW0FQ", "Dallas Cowboys"),
        VideoSource("NFL", "Denver Broncos", "UCDGdBexlDZA8T7hnweWWyow", "Denver Broncos"),
        VideoSource("NFL", "Detroit Lions", "UCv5J06V-ESk5_1uriG65f3w", "Detroit Lions"),
        VideoSource("NFL", "Green Bay Packers", "UCJtI-l6La0zniodFtSHYrBg", "Green Bay Packers"),
        VideoSource("NFL", "Houston Texans", "UCa_FcpOBe8G6VAR18RYS-aA", "Houston Texans"),
        VideoSource("NFL", "Indianapolis Colts", "UCyYn26HPC4HIedifGnNbjBw", "Indianapolis Colts"),
        VideoSource("NFL", "Jacksonville Jaguars", "UCsGacW6z0GedR-Wv45SBRZg", "Jacksonville Jaguars"),
        VideoSource("NFL", "Kansas City Chiefs", "UC-hXefb6XBFSubWz6Ezf_lA", "Kansas City Chiefs"),
        VideoSource("NFL", "Las Vegas Raiders", "UC1es5fp8FEK1L0EgHjCvmtQ", "Las Vegas Raiders"),
        VideoSource("NFL", "Los Angeles Chargers", "UCUyz_gEY_N-KBU4zjt2s-uQ", "Los Angeles Chargers"),
        VideoSource("NFL", "Los Angeles Rams", "UCyJ6yZdVUkBvt2vl4R03jcA", "Los Angeles Rams"),
        VideoSource("NFL", "Miami Dolphins", "UCHUSfEzpSRkUUsRkk_aJwDw", "Miami Dolphins"),
        VideoSource("NFL", "Minnesota Vikings", "UCcsw_KrB_wg5lQ5nXWR_LFA", "Minnesota Vikings"),
        VideoSource("NFL", "New Orleans Saints", "UCwuddf1JrodMlc5fYpVlrQA", "New Orleans Saints"),
        VideoSource("NFL", "New York Giants", "UCk2FqoG8dN5EAz5WU3A0D7A", "New York Giants"),
        VideoSource("NFL", "New York Jets", "UCROj9vBjc4ZW3AL4cd_BjHg", "New York Jets"),
        VideoSource("NFL", "Philadelphia Eagles", "UCaogx6OHpsGg0zuGRKsjbtQ", "Philadelphia Eagles"),
        VideoSource("NFL", "Pittsburgh Steelers", "UChaRXjMDs4ppKfnTPE6Z89w", "Pittsburgh Steelers"),
        VideoSource("NFL", "San Francisco 49ers", "UCeIOarQkwmGhimim9cDUTng", "San Francisco 49ers"),
        VideoSource("NFL", "Seattle Seahawks", "UCzkFCRiMcOBeef8xcaqipmw", "Seattle Seahawks"),
        VideoSource("NFL", "Tampa Bay Buccaneers", "UC0Wwu7r1ybaaR09ANhudTzA", "Tampa Bay Buccaneers"),
        VideoSource("NFL", "Tennessee Titans", "UCHBsqVkFraWvtNd1w0Qx4_g", "Tennessee Titans"),
        VideoSource("NFL", "Washington Commanders", "UC2a0ENbCZqIO5C1fWXGXZXA", "Washington Commanders"),
        VideoSource("NHL", "Anaheim Ducks", "UCM7xcVV9BAWEOuiXi0_wqWw", "Anaheim Ducks"),
        VideoSource("NHL", "Boston Bruins", "UCeNx7hBcFlZ4OXkd-18hJ-g", "Boston Bruins"),
        VideoSource("NHL", "Buffalo Sabres", "UCygaJ2FHLv2HkmGua22dDYg", "Buffalo Sabres"),
        VideoSource("NHL", "Calgary Flames", "UCFQqBMe3HSg6ltl09MlLHcQ", "Calgary Flames"),
        VideoSource("NHL", "Carolina Hurricanes", "UCsjx7L3gOJJYxmaEMiwxvVQ", "Carolina Hurricanes"),
        VideoSource("NHL", "Chicago Blackhawks", "UCCHMwCiwlE6MQ_i1kS31bEw", "Chicago Blackhawks"),
        VideoSource("NHL", "Colorado Avalanche", "UCM715eqbBCk1JE4zlAwYLqw", "Colorado Avalanche"),
        VideoSource("NHL", "Columbus Blue Jackets", "UCxdPjcb73fJilPpcRxgzi3A", "Columbus Blue Jackets"),
        VideoSource("NHL", "Dallas Stars", "UCxfgTxo6HUmnZkxHWFV5T-A", "Dallas Stars"),
        VideoSource("NHL", "Detroit Red Wings", "UCj_N4nmrUUiYd0_Vn5_as_w", "Detroit Red Wings"),
        VideoSource("NHL", "Edmonton Oilers", "UCyfbxrAcT9w7pHvDeYCtc0Q", "Edmonton Oilers"),
        VideoSource("NHL", "Florida Panthers", "UCSSc4wVk6telelb58RrLYdg", "Florida Panthers"),
        VideoSource("NHL", "Los Angeles Kings", "UCP1bDIMe-hTC2nJprRJHtRg", "Los Angeles Kings"),
        VideoSource("NHL", "Minnesota Wild", "UCQRr7SxnnndFYuuRUtOIEnA", "Minnesota Wild"),
        VideoSource("NHL", "Montreal Canadiens", "UCy8mtXf-Lxkyl6I6HMAq6-g", "Montreal Canadiens"),
        VideoSource("NHL", "Nashville Predators", "UCnFXrrRYVwI82BrrFvBxg0w", "Nashville Predators"),
        VideoSource("NHL", "New Jersey Devils", "UCTB0WLJJBDRFxtqPLndvw6g", "New Jersey Devils"),
        VideoSource("NHL", "New York Islanders", "UC33CtnOXm7fyNVGmT_3UcMA", "New York Islanders"),
        VideoSource("NHL", "New York Rangers", "UCXlX2t7ziIJpZQWZcrHGnow", "New York Rangers"),
        VideoSource("NHL", "Ottawa Senators", "UCtgGJaIlIzYE2Ney_P2ps9w", "Ottawa Senators"),
        VideoSource("NHL", "Philadelphia Flyers", "UCr6jSk2_SLOmjCG-3GeIStw", "Philadelphia Flyers"),
        VideoSource("NHL", "Pittsburgh Penguins", "UCykaXC_7OKsseaCnnq1bF-A", "Pittsburgh Penguins"),
        VideoSource("NHL", "San Jose Sharks", "UCxQ6TOrK5RtG1Rt3GI02EJA", "San Jose Sharks"),
        VideoSource("NHL", "Seattle Kraken", "UCxspiBq2xf5pLjz9_NMjoyw", "Seattle Kraken"),
        VideoSource("NHL", "St. Louis Blues", "UCtN4OcxSgiJhDMPXo5A5Gqg", "St. Louis Blues"),
        VideoSource("NHL", "Tampa Bay Lightning", "UCgC7zVCS9UJg-ziFINnwzyA", "Tampa Bay Lightning"),
        VideoSource("NHL", "Toronto Maple Leafs", "UCMrpTL3zZyNA5S1p9B3FhWg", "Toronto Maple Leafs"),
        VideoSource("NHL", "Utah Mammoth", "UCT0uj5F-RnIAqkp0XLSMaqg", "Utah Mammoth"),
        VideoSource("NHL", "Vancouver Canucks", "UCr-FENk9ztCt4cBLbL5pI-w", "Vancouver Canucks"),
        VideoSource("NHL", "Vegas Golden Knights", "UCyUzGmp1kAmlkNUzAqW9xJw", "Vegas Golden Knights"),
        VideoSource("NHL", "Washington Capitals", "UCAX21FrzWy76WBRtOX1LgbA", "Washington Capitals"),
        VideoSource("NHL", "Winnipeg Jets", "UCRaSe1OUiCAsgFJy8tWAPBw", "Winnipeg Jets")
    )
    val teams=mapOf(
        "NFL" to listOf("Arizona Cardinals", "Atlanta Falcons", "Baltimore Ravens", "Buffalo Bills", "Carolina Panthers", "Chicago Bears", "Cincinnati Bengals", "Cleveland Browns", "Dallas Cowboys", "Denver Broncos", "Detroit Lions", "Green Bay Packers", "Houston Texans", "Indianapolis Colts", "Jacksonville Jaguars", "Kansas City Chiefs", "Las Vegas Raiders", "Los Angeles Chargers", "Los Angeles Rams", "Miami Dolphins", "Minnesota Vikings", "New England Patriots", "New Orleans Saints", "New York Giants", "New York Jets", "Philadelphia Eagles", "Pittsburgh Steelers", "San Francisco 49ers", "Seattle Seahawks", "Tampa Bay Buccaneers", "Tennessee Titans", "Washington Commanders"),
        "NBA" to listOf("Atlanta Hawks", "Boston Celtics", "Brooklyn Nets", "Charlotte Hornets", "Chicago Bulls", "Cleveland Cavaliers", "Dallas Mavericks", "Denver Nuggets", "Detroit Pistons", "Golden State Warriors", "Houston Rockets", "Indiana Pacers", "LA Clippers", "Los Angeles Lakers", "Memphis Grizzlies", "Miami Heat", "Milwaukee Bucks", "Minnesota Timberwolves", "New Orleans Pelicans", "New York Knicks", "Oklahoma City Thunder", "Orlando Magic", "Philadelphia 76ers", "Phoenix Suns", "Portland Trail Blazers", "Sacramento Kings", "San Antonio Spurs", "Toronto Raptors", "Utah Jazz", "Washington Wizards"),
        "NHL" to listOf("Anaheim Ducks", "Boston Bruins", "Buffalo Sabres", "Calgary Flames", "Carolina Hurricanes", "Chicago Blackhawks", "Colorado Avalanche", "Columbus Blue Jackets", "Dallas Stars", "Detroit Red Wings", "Edmonton Oilers", "Florida Panthers", "Los Angeles Kings", "Minnesota Wild", "Montreal Canadiens", "Nashville Predators", "New Jersey Devils", "New York Islanders", "New York Rangers", "Ottawa Senators", "Philadelphia Flyers", "Pittsburgh Penguins", "San Jose Sharks", "Seattle Kraken", "St. Louis Blues", "Tampa Bay Lightning", "Toronto Maple Leafs", "Utah Mammoth", "Vancouver Canucks", "Vegas Golden Knights", "Washington Capitals", "Winnipeg Jets"),
        "MLB" to listOf("Arizona Diamondbacks", "Athletics", "Atlanta Braves", "Baltimore Orioles", "Boston Red Sox", "Chicago Cubs", "Chicago White Sox", "Cincinnati Reds", "Cleveland Guardians", "Colorado Rockies", "Detroit Tigers", "Houston Astros", "Kansas City Royals", "Los Angeles Angels", "Los Angeles Dodgers", "Miami Marlins", "Milwaukee Brewers", "Minnesota Twins", "New York Mets", "New York Yankees", "Philadelphia Phillies", "Pittsburgh Pirates", "San Diego Padres", "San Francisco Giants", "Seattle Mariners", "St. Louis Cardinals", "Tampa Bay Rays", "Texas Rangers", "Toronto Blue Jays", "Washington Nationals")
    )
    private val curated=listOf(
        "20270710" to VideoSource("Soccer", "CBS Sports Golazo", "UCET00YnetHT7tOpu12v8jxg", playlist="PLWvDauQBKnvI"),
        "20270710" to VideoSource("Soccer", "CBS Sports Golazo", "UCET00YnetHT7tOpu12v8jxg", playlist="PLcS6KNbFQ63k"),
        "20991231" to VideoSource("MLB", "MLB", "UCoLrcjPV5PbUrUyXq5mjc_A", playlist="PLIqB2kD80kq8"),
        "20270710" to VideoSource("NBA", "NBA", "UCWJ2lWNubArHWmf3FIHbfcQ", playlist="PLaMWIRum7wA0"),
        "20270710" to VideoSource("NBA", "NBA", "UCWJ2lWNubArHWmf3FIHbfcQ", playlist="PLb1hR8isM71Y"),
        "20270710" to VideoSource("NBA", "NBA", "UCWJ2lWNubArHWmf3FIHbfcQ", playlist="PLftRqjkDhxkg"),
        "20261208" to VideoSource("NFL", "NFL", "UCDVYQ4Zhbm3S2dlz7P1GBDg", playlist="PLCMQ1wF7FHZ0"),
        "20261215" to VideoSource("NFL", "NFL", "UCDVYQ4Zhbm3S2dlz7P1GBDg", playlist="PLXiDUnIhIfGM"),
        "20261215" to VideoSource("NFL", "NFL", "UCDVYQ4Zhbm3S2dlz7P1GBDg", playlist="PLfZIoTyaEUtU"),
        "20270710" to VideoSource("NHL", "NHL", "UCqFMzb-4AUf6WAIbl132QKA", playlist="PLXgxFhEvLHE0"),
        "20261214" to VideoSource("UFC", "UFC", "UCvgfXK4nTYKudb0rFR6noLA", playlist="PLa9_ciCV_Ngs"),
    )
    fun supplements(now:Long):List<VideoSource>{
        val today=GameCalendar.format(now,"yyyyMMdd")
        return curated.filter{it.first>=today}.map{it.second}
    }

    /** Balance the limited first fetch across leagues, then rotate into untouched team feeds. */
    fun discoverySources(league:String,completed:List<Match>,eligible:List<Highlight>,deferred:Set<String>):List<VideoSource>{
        val families=teams.keys.filter{league=="All Highlights" || it==league}
        val covered=eligible.filter{it.priority<=3}.mapNotNullTo(hashSetOf()){it.game?.id}
        val all=(teamPublishers+HighlightCatalog.sources.filter{it.team!=null}).associateBy{it.team}
        val grouped=families.map{family->
            val events=completed.filter{it.league==family && it.state=="post"}
                .sortedWith(compareBy<Match>{it.id in covered}.thenByDescending{it.start})
            val played=events.flatMap{listOf(it.first.name,it.second.name)}
            (played+teams.getValue(family)).asSequence().distinct().mapNotNull(all::get)
                .filter{it.channel !in deferred}.iterator()
        }
        val selected=mutableListOf<VideoSource>()
        val budget=if(families.size==1)10 else 20
        while(selected.size<budget && grouped.any{it.hasNext()}){
            for(pool in grouped)if(selected.size<budget && pool.hasNext())selected+=pool.next()
        }
        return selected
    }
    val combat=setOf("UFC","Boxing","MMA","BKFC","Wrestling")
    fun family(league:String)=when{
        league.startsWith("NCAA")->"NCAA"
        league in setOf("PFL","RIZIN","ONE Championship")->"MMA"
        league in setOf("ATP","WTA")->"Tennis"
        league in setOf("PGA Tour","LPGA")->"Golf"
        league in setOf("F1","NASCAR Cup","IndyCar")->"Motorsports"
        ScheduleSports.group(league)=="Soccer"->"Soccer"
        else->league
    }
}
internal data class HighlightGame(val id:String,val league:String,val first:String,val second:String)
