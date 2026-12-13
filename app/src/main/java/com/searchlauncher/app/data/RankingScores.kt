package com.searchlauncher.app.data

/**
 * Centralized ranking weights for search results.
 *
 * Final ordering is by [SearchResult.rankingScore] descending. Two paths feed it:
 * 1. Direct scores - smart actions, custom shortcuts, suggestions, widgets: a literal value chosen
 *    so the result lands at the desired position.
 * 2. Indexed scores - apps, app_shortcuts, snippets, shortcuts, contacts, calendar, downloads,
 *    web_saved, web_bookmarks: FuzzyMatch.calculateScore (0..100) + a namespace boost + optional
 *    context boost + usage.
 *
 * Approximate descending order of typical scores: 1600 timer smart action; 1200 custom shortcut
 * with explicit search term ("g cats"); 560 a typed web address; ~450-480 a page open in the
 * browser; ~500-800 a pinned favorite whose name starts with the query; ~150-250 indexed hits,
 * which usage history lifts to ~525 at most (varies by namespace, short-query boost, usage); 200
 * suggestion / widget result; 150 custom shortcut bare alias; 100 call / email smart action; 98-99
 * sms / add-contact smart action
 *
 * Learning is deliberately kept within one order of magnitude of the structural signals, so that
 * having picked something once at one exact query nudges the order rather than dictating it.
 *
 * FuzzyMatch's internal 0..100 scale (exact=100, prefix=90, word=85, acronym=80, contains=70,
 * typo=58-68, subsequence=10-60) lives in FuzzyMatch.kt - it's the match-quality signal that gets
 * *added* to the namespace boosts below.
 */
object RankingScores {
  // --- Smart actions (deterministic pattern matches on the whole query) ---
  const val SMART_ACTION_TIMER = 1600
  const val SMART_ACTION_ALARM = SMART_ACTION_TIMER
  const val SMART_ACTION_CALL = 100
  const val SMART_ACTION_EMAIL = 100
  const val SMART_ACTION_SMS = 99

  /**
   * A query that is itself a web address. Above a learned app or an open tab (~525) so Go opens the
   * site, and below an explicit shortcut search ("g cats") and a timer.
   */
  const val SMART_ACTION_URL = 560
  const val SMART_ACTION_ADD_CONTACT = 98

  // --- Direct scores outside the index pipeline ---
  const val CUSTOM_SHORTCUT_WITH_SEARCH_TERM = 1200
  const val CUSTOM_SHORTCUT_TRIGGER_ONLY = 150
  const val SUGGESTION = 200
  const val WIDGET_RESULT = 200

  /**
   * A search the user ran earlier through a shortcut (`sp daft punk`), offered again when the typed
   * text starts it or one of its words. FuzzyMatch's 85..100 plus up to 80 for how often and how
   * lately it ran lands it at ~195-300: among ordinary indexed hits, below an app the user has
   * learned to pick at these letters.
   */
  const val SHORTCUT_HISTORY_BASE = 110

  /**
   * The same, while that shortcut's key is typed (`sp `, `sp da`): just above the shortcut's live
   * suggestions, and far below the shortcut's own row, so Go still searches what was typed.
   */
  const val SHORTCUT_HISTORY_SCOPED = 210

  /**
   * Base score for a page open in the browser right now, with the FuzzyMatch score added on top.
   *
   * A direct score rather than a namespace boost, because "this page is open" says something about
   * what the user is working with rather than about how well the text matched. On the indexed scale
   * it lost constantly: anything with usage history behind it beat an open tab however well the tab
   * matched.
   *
   * Tracks the usage ceiling, which is what it has to clear to mean anything: an open tab lands
   * around 450-480, above an ordinary indexed hit (~250) and a partly-learned one, but below a
   * result the user has picked at this exact query before (~525). Lowering [QUERY_USAGE_SCORE_MAX]
   * without lowering this in step would make an open tab unbeatable.
   *
   * Sits below [CUSTOM_SHORTCUT_WITH_SEARCH_TERM] so that typing an explicit shortcut search still
   * wins — "g cats" means search, whatever happens to be open.
   */
  const val BROWSER_TAB_BASE = 380

  /**
   * Tabs must genuinely contain the query — FuzzyMatch's "contains" grade — rather than merely
   * fuzzy-match it. With a base score this high, a loose subsequence hit would bury exact matches
   * from everything else.
   */
  const val BROWSER_TAB_MIN_SCORE = 70

  // --- Index pipeline: namespace boost added to the FuzzyMatch score ---
  const val NAMESPACE_BOOST_APPS = 150
  const val NAMESPACE_BOOST_APP_SHORTCUTS = 130
  const val NAMESPACE_BOOST_SNIPPETS = 100
  /** Explicitly saved bookmarks outrank passively-recorded history. */
  const val NAMESPACE_BOOST_WEB_SAVED = 110
  const val NAMESPACE_BOOST_WEB_BOOKMARKS = 80
  const val NAMESPACE_BOOST_SHORTCUTS = 70
  const val NAMESPACE_BOOST_CONTACTS = 40
  const val NAMESPACE_BOOST_CALENDAR = 90
  const val NAMESPACE_BOOST_DOWNLOADS = 50
  const val NAMESPACE_BOOST_DEFAULT = 0

  // --- Context boosts stacked on top of the namespace boost ---
  /** Extra boost for apps / app_shortcuts when the user typed a very short query. */
  const val SHORT_QUERY_APP_BOOST = 200
  const val SHORT_QUERY_MAX_LENGTH = 2

  /**
   * Score assigned to a contact whose normalized phone number contains the query. Also used as the
   * threshold for the strong-match contact boost below.
   */
  const val CONTACT_PHONE_MATCH_SCORE = 85

  /**
   * Boost for contacts on 3+ char queries when they pass the strong-match threshold.
   *
   * Lifts a contact to just below an app with the same match grade ([NAMESPACE_BOOST_CONTACTS] +
   * this = [NAMESPACE_BOOST_APPS] - 1), so a contact and an app compete on how well the name
   * matched, and the app wins a tie. It used to be 120, which put every contact with a word
   * starting "team" above the Teams app.
   */
  const val CONTACT_STRONG_MATCH_MIN_QUERY_LENGTH = 3
  const val CONTACT_STRONG_MATCH_BOOST = NAMESPACE_BOOST_APPS - NAMESPACE_BOOST_CONTACTS - 1

  /** Boost for contacts the user has launched before with a 1-2 char query. */
  const val LEARNED_CONTACT_SHORT_QUERY_MAX_LENGTH = 2
  const val LEARNED_CONTACT_SHORT_QUERY_BOOST = 320

  // --- Favorites ---
  /**
   * Boost for a pinned favorite whose name starts with, or has a word starting with, the query (or
   * matches its acronym). Large enough that a favorite outranks an unpinned prefix match from the
   * first letter on, including an app with the short-query boost (~440), while a result the user
   * has picked at this exact query before can still pass it.
   */
  const val FAVORITE_BOOST = 300

  /** FuzzyMatch grade a favorite needs before [FAVORITE_BOOST] applies: acronym or better. */
  const val FAVORITE_MIN_MATCH_SCORE = 80

  // --- Usage-based boost: globalUsage * GLOBAL_BOOST + scaled query-usage points ---
  const val GLOBAL_USAGE_SCORE_BOOST = 5
  const val GLOBAL_USAGE_SCORE_CAP = 5

  /**
   * Points stored per query→result association. Picking a result records [QUERY_USAGE_POINTS_CAP]
   * against the exact query typed, and a fraction of it against each prefix of that query.
   */
  const val QUERY_USAGE_POINTS_CAP = 500

  /**
   * Score a fully-learned query→result association is worth, with fewer points scaled down
   * proportionally.
   *
   * Deliberately the same order of magnitude as the namespace boosts (80-150) and the FuzzyMatch
   * scale (0-100) rather than several times larger. It used to be worth 1000, which meant a single
   * pick at one exact query outweighed every structural signal combined: typing "tesla" put a
   * history entry above the Tesla app, because the app had only ever been picked at "tesl" and so
   * had learned nothing about the longer string. Learning should reorder near-equals, not overrule
   * an exact name match.
   */
  const val QUERY_USAGE_SCORE_MAX = 250

  // --- Filtering ---
  /** Documents whose finalScore is at or below this threshold are dropped before ranking. */
  const val MIN_CANDIDATE_SCORE = 30
}
