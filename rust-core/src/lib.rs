use jni::objects::{JClass, JString};
use jni::JNIEnv;

// Match the existing library's imported filename convention.
fn display_name(filename: &str) -> String {
    let name = filename.split_once('_').map_or(filename, |(_, tail)| tail);
    name.rsplit_once('.').map_or(filename, |(stem, _)| stem).to_owned()
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusic_nativeDisplayName(
    mut env: JNIEnv, _class: JClass, filename: JString,
) -> jni::sys::jstring {
    let name: String = match env.get_string(&filename) { Ok(s) => s.into(), Err(_) => return std::ptr::null_mut() };
    match env.new_string(display_name(&name)) { Ok(s) => s.into_raw(), Err(_) => std::ptr::null_mut() }
}

#[cfg(test)]
mod tests {
    use super::display_name;
    #[test] fn imported_names() {
        assert_eq!(display_name("123_Song.mp3"), "Song");
        assert_eq!(display_name("song"), "song");
        assert_eq!(display_name("123_song"), "123_song");
        assert_eq!(display_name("123_Песня.mp3"), "Песня");
    }
}

/// Sanitize an imported filename without permitting path separators.
fn safe_filename(name: &str) -> String {
    let cleaned: String = name.chars().map(|c| {
        if c.is_ascii_alphanumeric() || c.is_ascii_whitespace() && c == ' ' ||
            matches!(c, 'А'..='Я' | 'а'..='я' | 'Ё' | 'ё' | '.' | '_' | '-') { c } else { '_' }
    }).collect();
    let result: String = cleaned.trim().chars().take(100).collect();
    if result.is_empty() { "audio_file".to_owned() } else { result }
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusic_nativeSafeFilename(
    mut env: JNIEnv, _class: JClass, filename: JString,
) -> jni::sys::jstring {
    let name: String = match env.get_string(&filename) { Ok(s) => s.into(), Err(_) => return std::ptr::null_mut() };
    match env.new_string(safe_filename(&name)) { Ok(s) => s.into_raw(), Err(_) => std::ptr::null_mut() }
}

#[cfg(test)]
mod filename_tests {
    use super::safe_filename;
    #[test] fn sanitizes_paths() {
        assert_eq!(safe_filename("../a\\b.mp3"), ".._a_b.mp3");
        assert_eq!(safe_filename("  Песня.mp3  "), "Песня.mp3");
        assert_eq!(safe_filename(""), "audio_file");
        assert_eq!(safe_filename(&"a".repeat(120)).len(), 100);
    }
}
