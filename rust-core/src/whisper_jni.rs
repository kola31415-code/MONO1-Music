use jni::objects::{JFloatArray, JObject, JString};
use jni::sys::jstring;
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::Path;
use whisper_rs::{FullParams, SamplingStrategy, WhisperContext, WhisperContextParameters};

const SAMPLE_RATE: usize = 16_000;
const MAX_DURATION_SECONDS: usize = 20 * 60;
const MAX_SAMPLES: usize = SAMPLE_RATE * MAX_DURATION_SECONDS;
const MIN_MODEL_BYTES: u64 = 10 * 1024 * 1024;
const MAX_MODEL_BYTES: u64 = 512 * 1024 * 1024;
const MAX_TRANSCRIPT_CHARS: usize = 100_000;

fn validate_samples(samples: &[f32]) -> Result<(), &'static str> {
    if samples.is_empty() {
        return Err("audio is empty");
    }
    if samples.len() > MAX_SAMPLES {
        return Err("audio exceeds the 20-minute limit");
    }
    if samples.iter().any(|sample| !sample.is_finite() || sample.abs() > 1.0) {
        return Err("audio contains invalid PCM samples");
    }
    Ok(())
}

fn transcribe(model_path: &str, samples: &[f32]) -> Result<String, String> {
    validate_samples(samples).map_err(str::to_owned)?;

    let model = Path::new(model_path);
    let metadata = std::fs::metadata(model).map_err(|error| error.to_string())?;
    if !metadata.is_file()
        || metadata.len() < MIN_MODEL_BYTES
        || metadata.len() > MAX_MODEL_BYTES
    {
        return Err("Whisper model file size is outside the allowed range".into());
    }

    let context = WhisperContext::new_with_params(
        model,
        WhisperContextParameters::default(),
    )
    .map_err(|error| error.to_string())?;

    let mut state = context.create_state().map_err(|error| error.to_string())?;
    let mut params = FullParams::new(SamplingStrategy::Greedy { best_of: 1 });
    params.set_language(None);
    params.set_detect_language(true);
    params.set_n_threads(
        std::thread::available_parallelism()
            .map(|count| count.get())
            .unwrap_or(2)
            .clamp(1, 4) as i32,
    );
    params.set_no_context(true);
    params.set_no_timestamps(true);
    params.set_print_progress(false);
    params.set_print_realtime(false);
    params.set_print_special(false);

    state.full(params, samples).map_err(|error| error.to_string())?;

    let transcript = state
        .as_iter()
        .map(|segment| segment.to_string().trim().to_owned())
        .filter(|segment| !segment.is_empty())
        .collect::<Vec<_>>()
        .join("\n");

    if transcript.chars().count() > MAX_TRANSCRIPT_CHARS {
        return Err("transcript exceeds the text limit".into());
    }
    Ok(transcript)
}

fn make_string(env: &mut JNIEnv, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(string) => string.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_WhisperNative_transcribe(
    mut env: JNIEnv,
    _object: JObject,
    model_path: JString,
    samples: JFloatArray,
) -> jstring {
    let model_path: String = match env.get_string(&model_path) {
        Ok(value) => value.into(),
        Err(_) => return make_string(&mut env, ""),
    };
    if model_path.is_empty() {
        return make_string(&mut env, "");
    }

    let length = match env.get_array_length(&samples) {
        Ok(value) if value > 0 && value as usize <= MAX_SAMPLES => value as usize,
        _ => return make_string(&mut env, ""),
    };
    let mut pcm = vec![0.0_f32; length];
    if env.get_float_array_region(&samples, 0, &mut pcm).is_err() {
        return make_string(&mut env, "");
    }

    let transcript = catch_unwind(AssertUnwindSafe(|| transcribe(&model_path, &pcm)))
        .ok()
        .and_then(Result::ok)
        .unwrap_or_default();
    make_string(&mut env, &transcript)
}

#[cfg(test)]
mod tests {
    use super::{validate_samples, MAX_SAMPLES};

    #[test]
    fn rejects_empty_audio() {
        assert!(validate_samples(&[]).is_err());
    }

    #[test]
    fn rejects_audio_longer_than_twenty_minutes() {
        let samples = vec![0.0_f32; MAX_SAMPLES + 1];
        assert!(validate_samples(&samples).is_err());
    }

    #[test]
    fn rejects_non_finite_and_out_of_range_samples() {
        assert!(validate_samples(&[0.0, f32::NAN]).is_err());
        assert!(validate_samples(&[0.0, f32::INFINITY]).is_err());
        assert!(validate_samples(&[1.1]).is_err());
    }

    #[test]
    fn accepts_normalized_mono_pcm() {
        assert!(validate_samples(&[0.0, -0.5, 0.5, 1.0, -1.0]).is_ok());
    }
}
