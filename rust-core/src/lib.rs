use jni::objects::{JClass, JString};
use jni::sys::jboolean;
use jni::JNIEnv;

fn valid_metadata(title: &str, artist: &str, lyrics: &str) -> bool {
    title.chars().count() <= 200 && artist.chars().count() <= 200
        && lyrics.chars().count() <= 100_000
        && !title.contains('\0') && !artist.contains('\0') && !lyrics.contains('\0')
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeValidateMetadata(
    mut env: JNIEnv, _object: JClass, title: JString, artist: JString, lyrics: JString,
) -> jboolean {
    let title: String = match env.get_string(&title) { Ok(v) => v.into(), Err(_) => return 0 };
    let artist: String = match env.get_string(&artist) { Ok(v) => v.into(), Err(_) => return 0 };
    let lyrics: String = match env.get_string(&lyrics) { Ok(v) => v.into(), Err(_) => return 0 };
    if valid_metadata(&title, &artist, &lyrics) { 1 } else { 0 }
}

#[cfg(test)]
mod tests {
    use super::valid_metadata;
    #[test] fn accepts_normal_metadata() { assert!(valid_metadata("Song", "Artist", "Words")); }
    #[test] fn rejects_oversized_metadata() {
        assert!(!valid_metadata(&"x".repeat(201), "", ""));
        assert!(!valid_metadata("", "", &"x".repeat(100_001)));
    }
}


use id3::frame::{Lyrics, Picture, PictureType};
use id3::{Tag, TagLike, Version};
use std::path::Path;

fn read_metadata(path: &str) -> Result<String, String> {
    let tag = match id3::no_tag_ok(Tag::read_from_path(path)) {
        Ok(Some(tag)) => tag,
        Ok(None) => Tag::new(),
        Err(error) => return Err(error.to_string()),
    };
    let lyrics = tag.lyrics().next().map(|frame| frame.text.as_str()).unwrap_or("");
    serde_json::to_string(&serde_json::json!({
        "title": tag.title().unwrap_or(""),
        "artist": tag.artist().unwrap_or(""),
        "lyrics": lyrics
    })).map_err(|error| error.to_string())
}

fn write_metadata(path: &str, title: &str, artist: &str, lyrics: &str, cover_path: &str) -> Result<(), String> {
    if !valid_metadata(title, artist, lyrics) { return Err("invalid metadata".into()); }
    let file = Path::new(path);
    if !file.is_file() || !path.to_ascii_lowercase().ends_with(".mp3") {
        return Err("not an MP3 file".into());
    }
    let mut tag = match id3::no_tag_ok(Tag::read_from_path(path)) {
        Ok(Some(tag)) => tag,
        Ok(None) => Tag::new(),
        Err(error) => return Err(error.to_string()),
    };
    if title.trim().is_empty() { tag.remove_title(); } else { tag.set_title(title.trim()); }
    if artist.trim().is_empty() { tag.remove_artist(); } else { tag.set_artist(artist.trim()); }
    tag.remove_all_lyrics();
    if !lyrics.is_empty() {
        tag.add_frame(Lyrics { lang: "eng".to_string(), description: String::new(), text: lyrics.to_string() });
    }
    if !cover_path.is_empty() {
        let bytes = std::fs::read(cover_path).map_err(|e| e.to_string())?;
        if bytes.len() > 5 * 1024 * 1024 { return Err("cover too large".into()); }
        let lower = cover_path.to_ascii_lowercase();
        let mime = if lower.ends_with(".png") { "image/png" } else if lower.ends_with(".webp") { "image/webp" } else { "image/jpeg" };
        tag.remove_all_pictures();
        tag.add_frame(Picture {
            mime_type: mime.to_string(),
            picture_type: PictureType::CoverFront,
            description: String::new(),
            data: bytes,
        });
    }
    tag.write_to_path(path, Version::Id3v24).map_err(|e| e.to_string())
}

fn jstring_to_string(env: &mut JNIEnv, value: &JString) -> Result<String, String> {
    env.get_string(value).map(|v| v.into()).map_err(|e| e.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeReadMetadata(
    mut env: JNIEnv, _object: JClass, path: JString,
) -> jni::sys::jstring {
    let path = match jstring_to_string(&mut env, &path) { Ok(v) => v, Err(_) => return std::ptr::null_mut() };
    match read_metadata(&path).and_then(|json| env.new_string(json).map(|s| s.into_raw()).map_err(|e| e.to_string())) {
        Ok(value) => value, Err(_) => std::ptr::null_mut()
    }
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeWriteMetadata(
    mut env: JNIEnv, _object: JClass, path: JString, title: JString, artist: JString,
    lyrics: JString, cover_path: JString,
) -> jni::sys::jboolean {
    let path = match jstring_to_string(&mut env, &path) { Ok(v) => v, Err(_) => return 0 };
    let title = match jstring_to_string(&mut env, &title) { Ok(v) => v, Err(_) => return 0 };
    let artist = match jstring_to_string(&mut env, &artist) { Ok(v) => v, Err(_) => return 0 };
    let lyrics = match jstring_to_string(&mut env, &lyrics) { Ok(v) => v, Err(_) => return 0 };
    let cover = match jstring_to_string(&mut env, &cover_path) { Ok(v) => v, Err(_) => return 0 };
    if write_metadata(&path, &title, &artist, &lyrics, &cover).is_ok() { 1 } else { 0 }
}


#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeReadArtwork(
    mut env: JNIEnv, _object: JClass, path: JString,
) -> jni::sys::jbyteArray {
    let path = match jstring_to_string(&mut env, &path) { Ok(v) => v, Err(_) => return std::ptr::null_mut() };
    let tag = match id3::no_tag_ok(Tag::read_from_path(&path)) {
        Ok(Some(tag)) => tag,
        Ok(None) => return std::ptr::null_mut(),
        Err(_) => return std::ptr::null_mut(),
    };
    let Some(picture) = tag.pictures().next() else { return std::ptr::null_mut(); };
    match env.byte_array_from_slice(&picture.data) {
        Ok(array) => array.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}


fn scan_library(directory: &str, max_tracks: usize, max_total_bytes: u64) -> Result<String, String> {
    let mut entries: Vec<(String, u64, u128)> = Vec::new();
    for item in std::fs::read_dir(directory).map_err(|error| error.to_string())? {
        let item = item.map_err(|error| error.to_string())?;
        let kind = item.file_type().map_err(|error| error.to_string())?;
        if !kind.is_file() { continue; }
        let metadata = item.metadata().map_err(|error| error.to_string())?;
        let size = metadata.len();
        if size == 0 || size > max_total_bytes { continue; }
        let modified = metadata.modified().ok()
            .and_then(|time| time.duration_since(std::time::UNIX_EPOCH).ok())
            .map(|duration| duration.as_millis()).unwrap_or(0);
        entries.push((item.path().to_string_lossy().into_owned(), size, modified));
    }
    entries.sort_by(|a, b| b.2.cmp(&a.2).then_with(|| a.0.cmp(&b.0)));
    let mut selected = Vec::new();
    let mut total = 0_u64;
    for (path, size, modified) in entries {
        if selected.len() >= max_tracks { break; }
        if total.saturating_add(size) > max_total_bytes { continue; }
        total = total.saturating_add(size);
        selected.push(serde_json::json!({
            "path": path,
            "size": size,
            "modified_ms": modified
        }));
    }
    serde_json::to_string(&selected).map_err(|error| error.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeScanLibrary(
    mut env: JNIEnv, _object: JClass, directory: JString, max_tracks: jni::sys::jint,
    max_total_bytes: jni::sys::jlong,
) -> jni::sys::jstring {
    let directory = match jstring_to_string(&mut env, &directory) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    if max_tracks <= 0 || max_total_bytes <= 0 { return std::ptr::null_mut(); }
    match scan_library(&directory, max_tracks as usize, max_total_bytes as u64)
        .and_then(|json| env.new_string(json).map(|value| value.into_raw()).map_err(|error| error.to_string())) {
        Ok(value) => value,
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(test)]
mod library_tests {
    use super::scan_library;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn library_scan_skips_empty_files_and_obeys_count_and_size_limits() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-library-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("empty.mp3"), []).unwrap();
        fs::write(dir.join("first.mp3"), [1_u8, 2, 3]).unwrap();
        fs::write(dir.join("second.flac"), [4_u8, 5]).unwrap();

        let json = scan_library(dir.to_str().unwrap(), 1, 10).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&json).unwrap();
        assert_eq!(parsed.as_array().unwrap().len(), 1);
        let selected_size = parsed[0]["size"].as_u64().unwrap();
        assert!(selected_size == 2 || selected_size == 3);

        let limited = scan_library(dir.to_str().unwrap(), 10, 2).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&limited).unwrap();
        assert_eq!(parsed.as_array().unwrap().len(), 1);
        assert_eq!(parsed[0]["size"], 2);
        fs::remove_dir_all(dir).unwrap();
    }
}
