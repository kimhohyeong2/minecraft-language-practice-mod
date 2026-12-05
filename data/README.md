# Survival lexicon

`lexicon_ja_en.json` contains 212 lessons, including the existing mod gear and event IDs. Item, block and entity IDs use the Minecraft namespace. The base event IDs are `kotobacraft:rain`, `kotobacraft:run`, `kotobacraft:danger`, `kotobacraft:creeper_warning` and `kotobacraft:trade`. Some lessons deliberately teach a shorter survival word, such as 木 for an oak log and 鉄 for an iron ingot.

The `ja.accent_source` field gives the provenance of each word pattern. For 129 of the original 188 entries, the headword and reading matched UniDic-lite 1.0.8 directly. For 58 original compounds, phrases and names, the patterns are estimates from the Open JTalk frontend (pyopenjtalk-plus 0.4.1.post10). Sentence contours are teaching targets derived from accent phrases. Compound and sentence patterns can vary with phrasing. An explicit contour preserves phrase resets that a single nucleus cannot express.

Nuclei are counted in morae, with zero denoting heiban. `accent_variants` records alternate nuclei. For つるはし the lesson uses [3], allows the requested [0] variant, and includes UniDic-lite's [2]. For 松明 the dictionary gives [1,0]. An isolated odaka word has no following particle on which to observe the final drop.

English pronunciations use American English CMUdict readings with manually supplied game terms. The syllable array uses IPA and the primary stress index is zero-based. For multiword expressions the index selects a teaching emphasis. The JSON integrity test checks the reading, mora segmentation, contour size and stress index for every entry.
