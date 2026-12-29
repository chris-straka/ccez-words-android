package uk.ccez.words

// Each explanation follows its choice, even when the buttons are shuffled.
val questions = buildList {
    fun friends(lang: String, word: String, meaning: String, trap: String, example: String,
                translation: String, why: String, other: String) =
        add(Question(lang, Mode.FRIENDS, word, meaning, trap, why, other, translation, example))
    fun grammar(lang: String, sentence: String, answer: String, trap: String, translation: String,
                why: String, other: String) =
        add(Question(lang, Mode.GRAMMAR, sentence, answer, trap, why, other, translation))

    friends("fr", "actuellement", "currently", "actually",
        "Je travaille actuellement à Lyon.", "I currently work in Lyon.",
        "Actuellement tells you when the speaker works there, at the present time.",
        "To correct an impression, use en fait. En fait, je travaille à Lyon means “Actually, I work in Lyon.”")
    friends("fr", "une librairie", "a bookstore", "a library",
        "J’ai acheté ce livre à la librairie.", "I bought this book at the bookstore.",
        "A librairie sells books. Acheté tells you someone bought one.",
        "A place to borrow books is une bibliothèque.")
    friends("fr", "attendre", "to wait for", "to attend",
        "J’attends le train.", "I’m waiting for the train.",
        "Attendre means waiting for someone or something to arrive.",
        "To attend an event, use assister à, as in assister à un concert.")
    friends("fr", "éventuellement", "possibly", "eventually",
        "On pourrait éventuellement partir plus tôt.", "We could possibly leave earlier.",
        "Éventuellement leaves the plan open. Leaving earlier is an option.",
        "For something that happens in the end, use finir par. On a fini par partir means “We eventually left.”")
    friends("fr", "un avertissement", "a warning", "an advertisement",
        "Le joueur a reçu un avertissement.", "The player received a warning.",
        "Avertir means to warn. Here the player is being cautioned.",
        "A message promoting a product is une publicité.")
    friends("fr", "un raisin", "a grape", "a raisin",
        "Le raisin est mûr.", "The grape is ripe.",
        "Raisin names the fruit that grows on a vine. A single grape is often un grain de raisin.",
        "For the dried fruit, add sec. Un raisin sec is a raisin.")
    friends("fr", "sensible", "sensitive", "sensible",
        "Il est sensible au bruit.", "He’s sensitive to noise.",
        "Sensible describes how strongly something affects him. Noise bothers him.",
        "For good judgment, use raisonnable, as in une décision raisonnable.")
    friends("fr", "décevoir", "to disappoint", "to deceive",
        "J’ai peur de te décevoir.", "I’m afraid of disappointing you.",
        "Décevoir means falling short of someone’s hopes.",
        "Deliberately misleading someone is tromper quelqu’un.")
    friends("fr", "une location", "a rental", "a location",
        "Nous cherchons une location pour juillet.", "We’re looking for a rental for July.",
        "Louer means to rent. Une location here is a place to rent. Location can also mean the act of renting.",
        "For where something is, French usually uses un endroit or un emplacement.")
    friends("fr", "rester", "to stay", "to rest",
        "Tu peux rester ici.", "You can stay here.",
        "Rester ici means remaining in this place.",
        "To take a break, use se reposer. Tu peux te reposer means “You can rest.”")

    friends("de", "bekommen", "to receive", "to become",
        "Ich habe eine Nachricht bekommen.", "I received a message.",
        "Bekommen means getting something. Here it’s a message.",
        "A change of state takes werden. Ich werde müde means “I’m getting tired.”")
    friends("de", "das Gift", "poison", "a gift",
        "Das Gift wirkt schnell.", "The poison acts quickly.",
        "Gift is a toxic substance. Giftig means poisonous.",
        "A present you give someone is ein Geschenk.")
    friends("de", "eventuell", "possibly", "eventually",
        "Eventuell komme ich später.", "I might come later.",
        "Eventuell expresses uncertainty about coming. Später tells you when.",
        "For something that happens in the end, use schließlich or irgendwann.")
    friends("de", "der Chef", "the boss", "the cook",
        "Mein Chef ist im Büro.", "My boss is in the office.",
        "Chef usually means the person in charge at work.",
        "A cook is ein Koch or eine Köchin. A head chef is a Küchenchef or Küchenchefin.")
    friends("de", "brav", "well-behaved", "brave",
        "Der Hund ist sehr brav.", "The dog is very well-behaved.",
        "Brav praises how nicely the dog behaves.",
        "For facing danger with courage, use mutig.")
    friends("de", "der See", "the lake", "the sea",
        "Der See ist zugefroren.", "The lake has frozen over.",
        "The article der tells you See means a lake.",
        "With the article die, die See means the sea. Das Meer works too.")
    friends("de", "die Rente", "a pension", "rent",
        "Seine Rente reicht aus.", "His pension is enough.",
        "Rente here is income paid after retirement.",
        "The money you pay for an apartment is die Miete.")
    friends("de", "fast", "almost", "quickly",
        "Wir sind fast da.", "We’re almost there.",
        "Fast tells you how close you are to arriving.",
        "Schnell describes speed. Wir fahren schnell means “We’re driving fast.”")
    friends("de", "der Rat", "advice", "a rat",
        "Danke für deinen Rat.", "Thanks for your advice.",
        "Rat here is guidance someone has given you.",
        "The animal has a different ending and article, die Ratte.")
    friends("de", "bald", "soon", "hairless",
        "Bis bald!", "See you soon!",
        "Bald tells you the next meeting is a short time away.",
        "A bald head is eine Glatze. Kahl means bare or bald.")

    grammar("fr", "Ils n’opèrent ____ le dimanche.", "pas", "de", "They don’t operate on Sundays.",
        "The n’ before opèrent pairs with pas after it to mean “don’t operate.”",
        "De can introduce a noun after pas, as in pas de travail (no work). De alone doesn’t make the verb negative.")
    grammar("fr", "J’____ ai marre de cette pluie.", "en", "y", "I’m fed up with this rain.",
        "J’en ai marre is the whole expression for “I’m fed up.” Keep en even when you add de cette pluie.",
        "Y can point to a place, as in j’y vais (I’m going there). It doesn’t fit this expression.")
    grammar("fr", "Voici le livre ____ je parle.", "dont", "que", "Here’s the book I’m talking about.",
        "Start with je parle de ce livre. Dont carries the de from parler de.",
        "Que works when there’s no de. Je lis ce livre becomes le livre que je lis (the book I’m reading).")
    grammar("fr", "C’est le parc près ____ j’habite.", "duquel", "dont", "It’s the park I live near.",
        "Start with j’habite près du parc. Keep près and combine de with lequel to get près duquel, “near which.”",
        "Dont works with a verb like parler de. Le parc dont je parle is “the park I’m talking about.” You can’t put dont after près.")
    grammar("fr", "Nous ____ emmenions à la gare.", "vous", "votre", "We were taking you to the station.",
        "Vous tells us who we were taking. In French it goes before emmenions.",
        "Votre means “your” and needs a noun, as in votre ami (your friend).")
    grammar("fr", "Il faut que tu ____ là.", "sois", "es", "You need to be there.",
        "Il faut que expresses a requirement. It calls for the subjunctive form tu sois.",
        "Tu es là states a fact, “You’re there.” After il faut que the form changes.")
    grammar("fr", "Si j’avais le temps, je ____.", "viendrais", "viendrai", "If I had time, I would come.",
        "Si j’avais imagines a situation. Viendrais with an s means “would come.”",
        "Viendrai means “will come.” Use it with si j’ai le temps (if I have time).")
    grammar("fr", "Les clés que j’ai ____ sont ici.", "perdues", "perdu", "The keys I lost are here.",
        "Que points back to les clés, the thing lost, before j’ai. Add e for feminine and s for plural to get perdues.",
        "In J’ai perdu les clés (I lost the keys), les clés comes after the verb. That’s when perdu stays unchanged.")
    grammar("fr", "Tu penses à ton voyage ? Oui, j’____ pense.", "y", "en", "Are you thinking about your trip? Yes, I am.",
        "Je pense à mon voyage becomes j’y pense. Y replaces à mon voyage, “about my trip.”",
        "En replaces a phrase with de. Je parle de mon voyage becomes j’en parle (I’m talking about it).")
    grammar("fr", "Il est parti ____ une heure.", "il y a", "depuis", "He left an hour ago.",
        "Il y a une heure tells you when he left. Count back one hour from now.",
        "Il est parti depuis une heure also works, with a different focus. It means “He’s been gone for an hour.”")

    grammar("de", "Heute ____ zu Hause.", "bleibe ich", "ich bleibe", "I’m staying home today.",
        "Heute already fills the first slot in the sentence. The verb bleibe goes second, then ich.",
        "Ich bleibe heute zu Hause works when ich comes first. Adding heute before ich pushes the verb too far back.")
    grammar("de", "Wir haben beschlossen, hier ____ bleiben.", "zu", "für", "We decided to stay here.",
        "After beschlossen, the action we decided on is zu bleiben, “to stay.”",
        "Für means “for” before a noun, as in für eine Woche (for a week). It can’t introduce bleiben here.")
    grammar("de", "Ich weiß, dass er morgen ____.", "kommt", "kommen", "I know he’s coming tomorrow.",
        "Dass sends the verb to the end. Er still needs the form kommt, just as in er kommt.",
        "Kommen fits a plural subject, as in dass sie morgen kommen (that they’re coming tomorrow).")
    grammar("de", "Er ruft mich heute ____.", "an", "zu", "He’ll call me today.",
        "Anrufen means to phone someone. It splits into ruft and an, with an at the end.",
        "Zurufen means to call out to someone. You’d say er ruft mir zu, with mir instead of mich.")
    grammar("de", "Ich habe vergessen, dich ____.", "anzurufen", "zu anrufen", "I forgot to call you.",
        "Anrufen splits into an and rufen. Put zu between them and write anzurufen as one word.",
        "Zu goes before a simple verb, as in zu kommen. Anrufen has a separable prefix, so zu goes inside.")
    grammar("de", "Ich fahre mit ____ Zug.", "dem", "den", "I’m traveling by train.",
        "Mit calls for the dative form. Der Zug becomes mit dem Zug.",
        "Den Zug works in ich nehme den Zug (I’m taking the train), where the train is what I take.")
    grammar("de", "Das Buch liegt auf ____ Tisch.", "dem", "den", "The book is on the table.",
        "Liegt tells you where the book already is. Use auf dem Tisch for its position.",
        "Auf den Tisch gives a destination, as in putting the book onto the table.")
    grammar("de", "Ich lege das Buch auf ____ Tisch.", "den", "dem", "I put the book on the table.",
        "Lege moves the book to a destination. Auf den Tisch means onto the table.",
        "Auf dem Tisch describes where the book already is, as in das Buch liegt auf dem Tisch.")
    grammar("de", "Obwohl es regnet, ____ spazieren.", "gehen wir", "wir gehen", "Although it’s raining, we’re going for a walk.",
        "Obwohl es regnet fills the first slot. The verb gehen comes next, before wir.",
        "Wir gehen spazieren works on its own. After the opening clause, wir would push the verb out of second position.")
    grammar("de", "Sie ____ gestern nach Berlin gefahren.", "ist", "hat", "She went to Berlin yesterday.",
        "She traveled to a destination. Use sein for that trip, so sie ist gefahren.",
        "Hat works when she drove a specific vehicle, as in sie hat den Bus gefahren (she drove the bus).")
}
