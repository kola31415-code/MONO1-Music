use jni::objects::{JClass, JString};
use jni::sys::jboolean;
use jni::JNIEnv;

fn valid_metadata(title: &str, artist: &str, lyrics: &str) -> bool {
    title.chars().count() <= 200
        && artist.chars().count() <= 200
        && lyrics.chars().count() <= 100_000
        && !title.contains('\0')
        && !artist.contains('\0')
        && !lyrics.contains('\0')
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeValidateMetadata(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    artist: JString,
    lyrics: JString,
) -> jboolean {
    let title: String = match env.get_string(&title) { Ok(v) => v.into(), Err(_) => return 0 };
    let artist: String = match env.get_string(&artist) { Ok(v) => v.into(), Err(_) => return 0 };
    let lyrics: String = match env.get_string(&lyrics) { Ok(v) => v.into(), Err(_) => return 0 };
    if valid_metadata(&title, &artist, &lyrics) { 1 } else { 0 }
}

#[cfg(test)]
mod tests {
    use super::valid_metadata;

    #[test]
    fn accepts_normal_metadata() {
        assert!(valid_metadata("Song", "Artist", "Words"));
    }

    #[test]
    fn rejects_oversized_metadata() {
        assert!(!valid_metadata(&"x".repeat(201), "", ""));
        assert!(!valid_metadata("", "", &"x".repeat(100_001)));
    }
}
