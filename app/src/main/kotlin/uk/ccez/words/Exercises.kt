package uk.ccez.words

// Each explanation follows its choice, even when the buttons are shuffled.
val questions = buildList {
    fun grammar(lang: String, sentence: String, answer: String, trap: String, translation: String,
                why: String, other: String) =
        add(Question(lang, sentence, answer, trap, why, other, translation))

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
