use jni::objects::{JClass, JString};
use jni::JNIEnv;

// Match the existing library's imported filename convention.
fn display_name(filename: &str) -> String {
    let name = filename.split_once('_').map_or(filename, |(_, tail)| tail);
    name.rsplit_once('.').map_or(name, |(stem, _)| stem).to_owned()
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
        assert_eq!(display_name("123_Песня.mp3"), "Песня");
    }
}
