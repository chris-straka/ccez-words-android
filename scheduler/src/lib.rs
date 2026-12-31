//! Words vocabulary scheduling, shared by the service and offline apps.
//! FSRS snapshots use seconds. All app-facing times and intervals use ms.
use ccez_lang_core::fsrs::{Card, DAY, Grade};
use serde_json::{Value, json};

#[derive(Clone, Copy)]
pub struct Clock(Card);

impl Clock {
    /// Recover older saved intervals only when the full history is unavailable.
    /// A brand new card is different from an old step-zero learning card.
    pub fn read(snapshot: &str, at: i64, due: i64) -> Self {
        if let Ok(v) = serde_json::from_str::<Value>(snapshot) {
            if v["at"].is_u64() && v["due"].is_u64() {
                return Self(Card::from_json(&v));
            }
        }
        if at == 0 && due == 0 {
            return Self(Card::default());
        }
        let days = due.saturating_sub(at).max(0) / (DAY as i64 * 1000);
        let mut card = Card::from_json(&json!({
            "at": at.max(0)/1000, "due": due.max(0)/1000,
            "step": if days > 0 { 3 } else { 0 }
        }));
        if days > 0 {
            card.s = days.min(36500) as f64;
            card.reps = 1;
        }
        Self(card)
    }

    pub fn snapshot(self) -> String {
        self.0.to_json().to_string()
    }

    pub fn answer(self, grade: &str, at: i64) -> Option<Self> {
        let mut next = self.0;
        let rating = match grade {
            "AGAIN" => Grade::Again,
            "GOOD" => Grade::Good,
            "EASY" => Grade::Easy,
            _ => return None,
        };
        next.answer(rating, (at.max(0) / 1000) as u64);
        Some(Self(next))
    }

    pub fn delay_ms(self) -> i64 {
        (self.0.due.saturating_sub(self.0.at) * 1000) as i64
    }

    pub fn intervals(self, now: i64) -> [i64; 3] {
        ["AGAIN", "GOOD", "EASY"].map(|g| self.answer(g, now).unwrap().delay_ms())
    }
}

#[cfg(feature = "jni")]
mod android {
    use super::*;
    use ccez_lang_core::{Words, lexicon, sense};
    use jni::{
        JNIEnv,
        objects::{JObject, JString},
        sys::{jboolean, jstring},
    };

    // Untrusted filenames never become pack paths. Kotlin validates the source
    // and uses a staging directory before replacing a working dictionary.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_uk_ccez_words_WordsClock_install(
        mut env: JNIEnv,
        _: JObject,
        root: JString,
        lang: JString,
        source: JString,
    ) -> jboolean {
        let result = (|| -> jni::errors::Result<_> {
            let root: String = env.get_string(&root)?.into();
            let lang: String = env.get_string(&lang)?.into();
            let source: String = env.get_string(&source)?.into();
            Ok((2..=3).contains(&lang.len())
                && lang.bytes().all(|c| c.is_ascii_lowercase())
                && Words::new(root)
                    .install(&lang, std::path::Path::new(&source))
                    .is_ok())
        })();
        result.unwrap_or(false) as jboolean
    }

    #[unsafe(no_mangle)]
    pub extern "system" fn Java_uk_ccez_words_WordsClock_definition(
        mut env: JNIEnv,
        _: JObject,
        root: JString,
        lang: JString,
        term: JString,
        translation: JString,
    ) -> jstring {
        let result = (|| -> jni::errors::Result<_> {
            let root: String = env.get_string(&root)?.into();
            let lang: String = env.get_string(&lang)?.into();
            let term: String = env.get_string(&term)?.into();
            let translation: String = env.get_string(&translation)?.into();
            let words = Words::new(root);
            let answer = words.lookup(&lang, &term, None).and_then(|entry| {
                // A form entry starts with a grammar note, e.g. "inflection of
                // dénoncer: …". Read the lemma's actual English senses instead.
                let head = entry.lemma.clone().unwrap_or_else(|| entry.word.clone());
                let entry = entry
                    .lemma
                    .as_ref()
                    .and_then(|lemma| words.lookup(&lang, lemma, None))
                    .unwrap_or(entry);
                let glosses: Vec<_> = entry
                    .senses
                    .into_iter()
                    .flat_map(|s| s.meanings)
                    .map(|mut meaning| {
                        // Initial usage labels also hide the whole gloss from
                        // sense::likely, which ignores parenthesized notes.
                        if let Some((_, text)) =
                            meaning.strip_prefix('(').and_then(|s| s.split_once(") "))
                        {
                            meaning = text.trim().to_owned();
                        }
                        meaning
                    })
                    .filter(|m| {
                        !m.is_empty()
                            && !m.starts_with("inflection of ")
                            && lexicon::only_points_at(m).is_none()
                    })
                    .collect();
                let index = sense::likely(&glosses, &translation).unwrap_or(0);
                let gloss = glosses.get(index)?;
                Some(format!("{head}\n{gloss}"))
            });
            Ok(env.new_string(answer.unwrap_or_default())?.into_raw())
        })();
        result.unwrap_or(std::ptr::null_mut())
    }

    // Selection offsets from Android are UTF-16 code units, as on the wire.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_uk_ccez_words_WordsClock_selection(
        mut env: JNIEnv,
        _: JObject,
        raw: JString,
        start: i32,
        end: i32,
    ) -> jstring {
        let result = (|| -> jni::errors::Result<_> {
            let text: String = env.get_string(&raw)?.into();
            let data = ccez_lang_core::selection::selected(&text, start as usize, end as usize)
                .map(|(term, context)| {
                    let sentence = context
                        .as_ref()
                        .and_then(|c| c["sentence"].as_str())
                        .unwrap_or("");
                    let at = context
                        .as_ref()
                        .and_then(|c| c["start"].as_u64())
                        .unwrap_or(0);
                    format!("{term}\n{at}\n{sentence}")
                })
                .unwrap_or_default();
            Ok(env.new_string(data)?.into_raw())
        })();
        result.unwrap_or(std::ptr::null_mut())
    }

    // A single call for standalone cards. Kotlin keeps the snapshot opaque.
    #[unsafe(no_mangle)]
    pub extern "system" fn Java_uk_ccez_words_WordsClock_step(
        mut env: JNIEnv,
        _: JObject,
        raw: JString,
        at: i64,
        due: i64,
        now: i64,
        grade: JString,
    ) -> jstring {
        let result = (|| -> jni::errors::Result<_> {
            let state: String = env.get_string(&raw)?.into();
            let mark: String = env.get_string(&grade)?.into();
            let clock = Clock::read(&state, at, due);
            let data = if let Some(next) = clock.answer(&mark, now) {
                format!("{}|{}", next.delay_ms(), next.snapshot())
            } else {
                let [again, good, easy] = clock.intervals(now);
                format!("{again}|{good}|{easy}")
            };
            Ok(env.new_string(data)?.into_raw())
        })();
        result.unwrap_or(std::ptr::null_mut())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn buttons_are_real_answers_and_do_not_change_history() {
        let mut clock = Clock::read("", 0, 0);
        let mut now = 1_800_000_000_000;
        assert_eq!(clock.intervals(now), [120000, 600000, 16 * 86400000]);
        for grade in ["GOOD", "GOOD", "EASY", "AGAIN", "GOOD"] {
            let before = clock.snapshot();
            for (i, g) in ["AGAIN", "GOOD", "EASY"].iter().enumerate() {
                let mut native = clock.0;
                native.answer(
                    [Grade::Again, Grade::Good, Grade::Easy][i],
                    now as u64 / 1000,
                );
                assert_eq!(clock.intervals(now)[i] + now, native.due as i64 * 1000);
                assert_eq!(clock.answer(g, now).unwrap().0, native);
            }
            assert_eq!(before, clock.snapshot());
            clock = clock.answer(grade, now).unwrap();
            now += clock.delay_ms();
        }
        assert_eq!(clock.0.reps, 5);
        assert_eq!(clock.0.lapses, 1);
    }

    #[test]
    fn old_day_interval_is_carried_forward() {
        let clock = Clock::read("", 1000, 1000 + 7 * 86400000);
        assert_eq!(clock.0.s, 7.0);
        assert!(clock.intervals(1000 + 7 * 86400000)[1] > 7 * 86400000);
    }
}
