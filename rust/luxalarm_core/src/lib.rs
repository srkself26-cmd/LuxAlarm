use jni::objects::JClass;
use jni::sys::jint;
use jni::JNIEnv;

/// Computes the 0..=100 Wake-up Efficiency Score from aggregate session metrics.
pub fn compute_efficiency_score(
    auto_light_rate_percent: i32,
    avg_reaction_seconds: i32,
    relapse_rate_percent: i32,
) -> i32 {
    let speed_factor = (100.0_f32 - (avg_reaction_seconds as f32 * 1.5)).clamp(0.0, 100.0);
    let no_relapse_factor = (100 - relapse_rate_percent).clamp(0, 100) as f32;
    let score = (auto_light_rate_percent as f32 * 0.45)
        + (speed_factor * 0.30)
        + (no_relapse_factor * 0.25);
    score.round().clamp(0.0, 100.0) as i32
}

/// Computes current and best consecutive-day streaks from sorted epoch-day values.
pub fn compute_streaks_from_sorted_days(sorted_days: &[i64], today_epoch_day: i64) -> (i32, i32) {
    if sorted_days.is_empty() {
        return (0, 0);
    }

    let mut best = 1;
    let mut run = 1;
    for pair in sorted_days.windows(2) {
        if pair[1] == pair[0] + 1 {
            run += 1;
            if run > best {
                best = run;
            }
        } else if pair[1] != pair[0] {
            run = 1;
        }
    }

    let last = *sorted_days.last().unwrap();
    let current = if last == today_epoch_day || last == today_epoch_day - 1 {
        let mut c = 1;
        for i in (0..sorted_days.len() - 1).rev() {
            if sorted_days[i] == sorted_days[i + 1] - 1 {
                c += 1;
            } else if sorted_days[i] != sorted_days[i + 1] {
                break;
            }
        }
        c
    } else {
        0
    };

    (current, best)
}

#[no_mangle]
pub extern "system" fn Java_com_dsalmun_luxalarm_NativeCore_computeEfficiencyScore(
    _env: JNIEnv,
    _class: JClass,
    auto_light_rate_percent: jint,
    avg_reaction_seconds: jint,
    relapse_rate_percent: jint,
) -> jint {
    compute_efficiency_score(
        auto_light_rate_percent,
        avg_reaction_seconds,
        relapse_rate_percent,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn efficiency_score_matches_kotlin_formula() {
        assert_eq!(compute_efficiency_score(100, 0, 0), 100);
        assert_eq!(compute_efficiency_score(50, 20, 50), 56);
    }

    #[test]
    fn streak_calculation_handles_gaps_and_today() {
        assert_eq!(compute_streaks_from_sorted_days(&[10, 11, 12], 12), (3, 3));
        assert_eq!(compute_streaks_from_sorted_days(&[1, 2, 3, 10, 11], 11), (2, 3));
        assert_eq!(compute_streaks_from_sorted_days(&[1, 2, 3], 10), (0, 3));
    }
}
