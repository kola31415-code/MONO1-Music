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

const MAX_MP3_BYTES: u64 = 300 * 1024 * 1024;

fn validate_mp3_file(path: &str) -> Result<(), String> {
    let file = Path::new(path);
    let is_mp3 = file.extension().and_then(|extension| extension.to_str())
        .map(|extension| extension.eq_ignore_ascii_case("mp3"))
        .unwrap_or(false);
    if !is_mp3 { return Err("not an MP3 file".into()); }
    let metadata = std::fs::metadata(file).map_err(|error| error.to_string())?;
    if !metadata.is_file() || metadata.len() == 0 || metadata.len() > MAX_MP3_BYTES {
        return Err("MP3 file size is outside the allowed range".into());
    }
    Ok(())
}

fn read_id3_tag(path: &str) -> Result<Option<Tag>, String> {
    let parsed = id3::no_tag_ok(Tag::read_from_path(path)).map_err(|error| error.to_string())?;
    if parsed.is_some() { return Ok(parsed); }

    // Some malformed ID3 headers are classified by the parser as "no tag".
    // Preserve the distinction: an ID3 signature with an unreadable tag is
    // corruption, not an untagged MP3, and must never be silently overwritten.
    use std::io::Read;
    let mut file = std::fs::File::open(path).map_err(|error| error.to_string())?;
    let mut signature = [0_u8; 3];
    let count = file.read(&mut signature).map_err(|error| error.to_string())?;
    if count == 3 && &signature == b"ID3" {
        return Err("malformed or truncated ID3 tag".into());
    }
    Ok(None)
}

fn read_metadata(path: &str) -> Result<String, String> {
    validate_mp3_file(path)?;
    let tag = match read_id3_tag(path)? {
        Some(tag) => tag,
        None => Tag::new(),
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
    validate_mp3_file(path)?;
    let mut tag = match read_id3_tag(path)? {
        Some(tag) => tag,
        None => Tag::new(),
    };
    if title.trim().is_empty() { tag.remove_title(); } else { tag.set_title(title.trim()); }
    if artist.trim().is_empty() { tag.remove_artist(); } else { tag.set_artist(artist.trim()); }
    tag.remove_all_lyrics();
    if !lyrics.is_empty() {
        tag.add_frame(Lyrics { lang: "eng".to_string(), description: String::new(), text: lyrics.to_string() });
    }
    if !cover_path.is_empty() {
        use std::io::Read;
        const MAX_COVER_BYTES: u64 = 5 * 1024 * 1024;
        let file = std::fs::File::open(cover_path).map_err(|e| e.to_string())?;
        if !file.metadata().map_err(|e| e.to_string())?.is_file() {
            return Err("cover is not a regular file".into());
        }
        let mut bytes = Vec::new();
        file.take(MAX_COVER_BYTES + 1).read_to_end(&mut bytes).map_err(|e| e.to_string())?;
        if bytes.len() as u64 > MAX_COVER_BYTES { return Err("cover too large".into()); }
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
    if validate_mp3_file(&path).is_err() { return std::ptr::null_mut(); }
    let tag = match id3::no_tag_ok(Tag::read_from_path(&path)) {
        Ok(Some(tag)) => tag,
        Ok(None) => return std::ptr::null_mut(),
        Err(_) => return std::ptr::null_mut(),
    };
    let Some(picture) = tag.pictures().next() else { return std::ptr::null_mut(); };
    if picture.data.len() > 5 * 1024 * 1024 { return std::ptr::null_mut(); }
    match env.byte_array_from_slice(&picture.data) {
        Ok(array) => array.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}


const MAX_LIBRARY_TRACK_BYTES: u64 = 300 * 1024 * 1024;

fn scan_library(directory: &str, max_tracks: usize, max_total_bytes: u64) -> Result<String, String> {
    let mut entries: Vec<(String, u64, u128)> = Vec::new();
    for item in std::fs::read_dir(directory).map_err(|error| error.to_string())? {
        let item = item.map_err(|error| error.to_string())?;
        let name = item.file_name();
        let name = name.to_string_lossy();
        if name.starts_with(".mono-edit-")
            || name.starts_with(".mono-backup-")
            || (name.starts_with("mono-import-") && name.ends_with(".part"))
        {
            continue;
        }
        let kind = item.file_type().map_err(|error| error.to_string())?;
        if !kind.is_file() { continue; }
        let metadata = item.metadata().map_err(|error| error.to_string())?;
        let size = metadata.len();
        if size == 0 || size > max_total_bytes || size > MAX_LIBRARY_TRACK_BYTES { continue; }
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


fn library_index(directory: &str, max_tracks: usize, max_total_bytes: u64, cached_json: &str) -> Result<String, String> {
    if cached_json.len() > 1_000_000 { return Err("metadata cache too large".into()); }
    let cached: serde_json::Value = serde_json::from_str(cached_json).unwrap_or_else(|_| serde_json::json!([]));
    let mut cache_by_path = std::collections::HashMap::new();
    if let Some(items) = cached.as_array() {
        for item in items {
            if let Some(path) = item.get("path").and_then(|v| v.as_str()) {
                cache_by_path.insert(path.to_string(), item.clone());
            }
        }
    }
    let scanned: serde_json::Value = serde_json::from_str(&scan_library(directory, max_tracks, max_total_bytes)?) 
        .map_err(|error| error.to_string())?;
    let mut output = Vec::new();
    if let Some(items) = scanned.as_array() {
        for item in items {
            let path = item.get("path").and_then(|v| v.as_str()).unwrap_or("");
            let size = item.get("size").and_then(|v| v.as_u64()).unwrap_or(0);
            let modified = item.get("modified_ms").and_then(|v| v.as_u64()).unwrap_or(0);
            let cached_item = cache_by_path.get(path).filter(|cached| {
                cached.get("size").and_then(|v| v.as_u64()) == Some(size)
                    && cached.get("modified_ms").and_then(|v| v.as_u64()) == Some(modified)
            });
            // Only explicitly successful parses are reusable. Legacy rows without
            // this flag are re-read once, so pre-fix blank failures cannot persist forever.
            let reusable_cache = cached_item.filter(|cached| {
                cached.get("metadata_valid").and_then(|v| v.as_bool()) == Some(true)
            });
            let (title, artist, metadata_valid) = if let Some(cached) = reusable_cache {
                (
                    cached.get("title").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                    cached.get("artist").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                    true,
                )
            } else if path.to_ascii_lowercase().ends_with(".mp3") {
                match read_id3_tag(path) {
                    Ok(Some(tag)) => (
                        tag.title().unwrap_or("").to_string(),
                        tag.artist().unwrap_or("").to_string(),
                        true,
                    ),
                    Ok(None) => (String::new(), String::new(), true),
                    Err(_) => (String::new(), String::new(), false),
                }
            } else { (String::new(), String::new(), true) };
            output.push(serde_json::json!({
                "path": path, "size": size, "modified_ms": modified,
                "title": title, "artist": artist, "metadata_valid": metadata_valid
            }));
        }
    }
    serde_json::to_string(&output).map_err(|error| error.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeScanLibraryIndex(
    mut env: JNIEnv, _object: JClass, directory: JString, max_tracks: jni::sys::jint,
    max_total_bytes: jni::sys::jlong, cached_json: JString,
) -> jni::sys::jstring {
    let directory = match jstring_to_string(&mut env, &directory) { Ok(value) => value, Err(_) => return std::ptr::null_mut() };
    let cached = match jstring_to_string(&mut env, &cached_json) { Ok(value) => value, Err(_) => return std::ptr::null_mut() };
    if max_tracks <= 0 || max_total_bytes <= 0 { return std::ptr::null_mut(); }
    match library_index(&directory, max_tracks as usize, max_total_bytes as u64, &cached)
        .and_then(|json| env.new_string(json).map(|value| value.into_raw()).map_err(|error| error.to_string())) {
        Ok(value) => value, Err(_) => std::ptr::null_mut()
    }
}

#[cfg(test)]
mod library_track_size_tests {
    use super::{scan_library, MAX_LIBRARY_TRACK_BYTES};
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn library_scan_enforces_per_track_limit_independently_of_total_limit() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-track-size-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("allowed.mp3"), [1_u8, 2, 3]).unwrap();
        let oversized = fs::File::create(dir.join("oversized.mp3")).unwrap();
        oversized.set_len(MAX_LIBRARY_TRACK_BYTES + 1).unwrap();

        let json = scan_library(dir.to_str().unwrap(), 10, 1024 * 1024 * 1024).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&json).unwrap();
        assert_eq!(parsed.as_array().unwrap().len(), 1);
        assert!(parsed[0]["path"].as_str().unwrap().ends_with("allowed.mp3"));
        fs::remove_dir_all(dir).unwrap();
    }
}

#[cfg(test)]
mod library_transaction_file_tests {
    use super::scan_library;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn library_scan_hides_interrupted_metadata_transaction_files() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-transaction-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("track.mp3"), [1_u8, 2, 3]).unwrap();
        fs::write(dir.join(".mono-edit-interrupted.mp3"), [4_u8, 5, 6]).unwrap();
        fs::write(dir.join(".mono-backup-interrupted.mp3"), [7_u8, 8, 9]).unwrap();
        fs::write(dir.join("mono-import-interrupted.part"), [10_u8, 11]).unwrap();

        let json = scan_library(dir.to_str().unwrap(), 10, 100).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&json).unwrap();
        let paths: Vec<&str> = parsed.as_array().unwrap().iter()
            .map(|entry| entry["path"].as_str().unwrap()).collect();
        assert_eq!(paths.len(), 1);
        assert!(paths[0].ends_with("track.mp3"));
        fs::remove_dir_all(dir).unwrap();
    }
}

#[cfg(test)]
mod library_cache_tests {
    use super::library_index;
    use serde_json::json;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn reuses_metadata_only_when_file_fingerprint_matches() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-cache-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("song.mp3");
        fs::write(&path, [1_u8, 2, 3, 4]).unwrap();
        let size = 4_u64;
        let modified = fs::metadata(&path).unwrap().modified().unwrap()
            .duration_since(UNIX_EPOCH).unwrap().as_millis() as u64;
        let cached = json!([{
            "path": path.to_string_lossy(), "size": size,
            "modified_ms": modified, "title": "Cached title", "artist": "Cached artist",
            "metadata_valid": true
        }]).to_string();
        let result = library_index(dir.to_str().unwrap(), 10, 100, &cached).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&result).unwrap();
        assert_eq!(parsed[0]["title"], "Cached title");
        assert_eq!(parsed[0]["artist"], "Cached artist");
        let stale = json!([{
            "path": path.to_string_lossy(), "size": 999,
            "modified_ms": modified, "title": "Stale title", "artist": "Stale artist"
        }]).to_string();
        let refreshed = library_index(dir.to_str().unwrap(), 10, 100, &stale).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&refreshed).unwrap();
        assert_eq!(parsed[0]["title"], "");
        assert_eq!(parsed[0]["artist"], "");
        fs::remove_dir_all(dir).unwrap();
    }
}

#[cfg(test)]
mod cover_limit_tests {
    use super::write_metadata;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn oversized_cover_does_not_modify_track() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-cover-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        let track = dir.join("track.mp3");
        let cover = dir.join("cover.jpg");
        fs::write(&track, [1_u8, 2, 3]).unwrap();
        fs::write(&cover, vec![0_u8; 5 * 1024 * 1024 + 1]).unwrap();
        assert!(write_metadata(track.to_str().unwrap(), "Title", "Artist", "", cover.to_str().unwrap()).is_err());
        assert_eq!(fs::read(&track).unwrap(), [1_u8, 2, 3]);
        fs::remove_dir_all(dir).unwrap();
    }
}

#[cfg(test)]
mod cache_boundary_tests {
    use super::library_index;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    #[test]
    fn rejects_oversized_cache() {
        assert!(library_index(".", 1, 1, &" ".repeat(1_000_001)).is_err());
    }

    #[test]
    fn corrupt_id3_metadata_is_not_cached_as_a_permanent_blank_result() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-corrupt-id3-cache-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("damaged.mp3");
        fs::write(&path, b"ID3\x04\x00\x00\x00\x00\x10\x00").unwrap();

        let first = library_index(dir.to_str().unwrap(), 10, 100, "[]").unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&first).unwrap();
        assert_eq!(parsed[0]["metadata_valid"], false);
        assert_eq!(parsed[0]["title"], "");

        // Reusing the emitted cache must retry the malformed tag instead of
        // treating the blank fallback as a successful metadata read.
        let second = library_index(dir.to_str().unwrap(), 10, 100, &first).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&second).unwrap();
        assert_eq!(parsed[0]["metadata_valid"], false);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn legacy_blank_cache_is_reparsed_instead_of_trusted() {
        use id3::{Tag, Version};
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-legacy-blank-cache-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("song.mp3");
        let mut tag = Tag::new();
        tag.set_title("Recovered title");
        tag.write_to_path(&path, Version::Id3v24).unwrap();
        let metadata = fs::metadata(&path).unwrap();
        let size = metadata.len();
        let modified = metadata.modified().unwrap()
            .duration_since(UNIX_EPOCH).unwrap().as_millis() as u64;
        let legacy_cache = serde_json::json!([{
            "path": path.to_string_lossy(), "size": size,
            "modified_ms": modified, "title": "", "artist": ""
        }]).to_string();

        let result = library_index(dir.to_str().unwrap(), 10, 100_000, &legacy_cache).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&result).unwrap();
        assert_eq!(parsed[0]["title"], "Recovered title");
        assert_eq!(parsed[0]["metadata_valid"], true);
        fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn stale_timestamp_does_not_reuse_metadata() {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let dir = std::env::temp_dir().join(format!("mono-timestamp-test-{unique}"));
        fs::create_dir_all(&dir).unwrap();
        let path = dir.join("track.mp3");
        fs::write(&path, [1_u8, 2, 3]).unwrap();
        let modified = fs::metadata(&path).unwrap().modified().unwrap()
            .duration_since(UNIX_EPOCH).unwrap().as_millis() as u64;
        let cache = serde_json::json!([{
            "path": path.to_string_lossy(), "size": 3,
            "modified_ms": modified + 1, "title": "Stale", "artist": "Stale"
        }]).to_string();
        let result = library_index(dir.to_str().unwrap(), 10, 100, &cache).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&result).unwrap();
        assert_eq!(parsed[0]["title"], "");
        assert_eq!(parsed[0]["artist"], "");
        fs::remove_dir_all(dir).unwrap();
    }
}

#[cfg(test)]
mod metadata_boundary_tests {
    use super::valid_metadata;

    #[test]
    fn accepts_exact_character_limits() {
        assert!(valid_metadata(&"界".repeat(200), &"a".repeat(200), &"é".repeat(100_000)));
    }

    #[test]
    fn rejects_nulls_and_excess_characters() {
        assert!(!valid_metadata("a\0b", "", ""));
        assert!(!valid_metadata("", "a\0b", ""));
        assert!(!valid_metadata("", "", "a\0b"));
        assert!(!valid_metadata("", &"界".repeat(201), ""));
    }
}


#[cfg(test)]
mod mp3_file_boundary_tests {
    use super::{validate_mp3_file, write_metadata, MAX_MP3_BYTES};
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn test_path(extension: &str) -> std::path::PathBuf {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        std::env::temp_dir().join(format!("mono-boundary-{unique}.{extension}"))
    }

    #[test]
    fn rejects_non_mp3_and_empty_files_before_id3_parsing() {
        let other = test_path("txt");
        let empty = test_path("mp3");
        fs::write(&other, b"not audio").unwrap();
        fs::write(&empty, []).unwrap();
        assert!(validate_mp3_file(other.to_str().unwrap()).is_err());
        assert!(validate_mp3_file(empty.to_str().unwrap()).is_err());
        assert!(write_metadata(other.to_str().unwrap(), "Title", "Artist", "", "").is_err());
        fs::remove_file(other).unwrap();
        fs::remove_file(empty).unwrap();
    }

    #[test]
    fn rejects_oversized_mp3_before_reading_id3_frames() {
        let oversized = test_path("mp3");
        let file = fs::File::create(&oversized).unwrap();
        file.set_len(MAX_MP3_BYTES + 1).unwrap();
        assert!(validate_mp3_file(oversized.to_str().unwrap()).is_err());
        assert!(write_metadata(oversized.to_str().unwrap(), "Title", "Artist", "", "").is_err());
        fs::remove_file(oversized).unwrap();
    }
}


fn filter_library_rows(encoded_rows: &str, query: &str, sort_mode: i32) -> Result<String, String> {
    const MAX_ROWS_JSON_BYTES: usize = 2 * 1024 * 1024;
    if encoded_rows.len() > MAX_ROWS_JSON_BYTES { return Err("library rows too large".into()); }
    if query.chars().count() > 512 { return Err("search query too long".into()); }

    let rows: Vec<serde_json::Value> = serde_json::from_str(encoded_rows)
        .map_err(|error| error.to_string())?;
    if rows.len() > 500 { return Err("too many library rows".into()); }

    let query = query.trim().to_lowercase();
    let mut matched: Vec<(usize, String, String)> = Vec::new();
    for (position, row) in rows.iter().enumerate() {
        if row.get("playlistMember").and_then(|value| value.as_bool()) == Some(false) {
            continue;
        }
        let title = row.get("title").and_then(|value| value.as_str()).unwrap_or("");
        let artist = row.get("artist").and_then(|value| value.as_str()).unwrap_or("");
        let file_name = row.get("fileName").and_then(|value| value.as_str()).unwrap_or("");
        if !query.is_empty()
            && !title.to_lowercase().contains(&query)
            && !artist.to_lowercase().contains(&query)
            && !file_name.to_lowercase().contains(&query)
        {
            continue;
        }
        let index = row.get("index").and_then(|value| value.as_u64())
            .and_then(|value| usize::try_from(value).ok()).unwrap_or(position);
        matched.push((index, title.to_lowercase(), artist.to_lowercase()));
    }

    match sort_mode {
        1 => matched.sort_by(|left, right| left.1.cmp(&right.1).then_with(|| left.0.cmp(&right.0))),
        2 => matched.sort_by(|left, right| left.2.cmp(&right.2)
            .then_with(|| left.1.cmp(&right.1)).then_with(|| left.0.cmp(&right.0))),
        _ => {}
    }
    let indices: Vec<usize> = matched.into_iter().map(|(index, _, _)| index).collect();
    serde_json::to_string(&indices).map_err(|error| error.to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeFilterLibrary(
    mut env: JNIEnv,
    _object: JClass,
    encoded_rows: JString,
    query: JString,
    sort_mode: jni::sys::jint,
) -> jni::sys::jstring {
    let rows = match jstring_to_string(&mut env, &encoded_rows) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    let query = match jstring_to_string(&mut env, &query) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    match filter_library_rows(&rows, &query, sort_mode)
        .and_then(|value| env.new_string(value).map(|string| string.into_raw()).map_err(|error| error.to_string())) {
        Ok(value) => value,
        Err(_) => std::ptr::null_mut(),
    }
}

#[cfg(test)]
mod library_filter_tests {
    use super::filter_library_rows;

    fn sample_rows() -> String {
        serde_json::json!([
            {"index": 0, "title": "Beta", "artist": "Zulu", "fileName": "b.mp3", "playlistMember": true},
            {"index": 1, "title": "Alpha", "artist": "Able", "fileName": "a.mp3", "playlistMember": true},
            {"index": 2, "title": "Gamma", "artist": "Mira", "fileName": "g.mp3", "playlistMember": false}
        ]).to_string()
    }

    #[test]
    fn filters_by_title_artist_and_file_name_case_insensitively() {
        let rows = sample_rows();
        assert_eq!(filter_library_rows(&rows, "ALP", 0).unwrap(), "[1]");
        assert_eq!(filter_library_rows(&rows, "zUlU", 0).unwrap(), "[0]");
        assert_eq!(filter_library_rows(&rows, "B.MP3", 0).unwrap(), "[0]");
    }

    #[test]
    fn sorts_by_title_or_artist_and_respects_playlist_membership() {
        let rows = sample_rows();
        assert_eq!(filter_library_rows(&rows, "", 0).unwrap(), "[0,1]");
        assert_eq!(filter_library_rows(&rows, "", 1).unwrap(), "[1,0]");
        assert_eq!(filter_library_rows(&rows, "", 2).unwrap(), "[1,0]");
    }

    #[test]
    fn rejects_invalid_or_oversized_input() {
        assert!(filter_library_rows("not json", "", 0).is_err());
        assert!(filter_library_rows("[]", &"x".repeat(513), 0).is_err());
        assert!(filter_library_rows(&" ".repeat(2 * 1024 * 1024 + 1), "", 0).is_err());
    }
}


use std::sync::atomic::{AtomicU64, Ordering};
use std::time::{SystemTime, UNIX_EPOCH};

static MP3_WRITE_COUNTER: AtomicU64 = AtomicU64::new(0);

fn write_metadata_atomic(
    path: &str,
    title: &str,
    artist: &str,
    lyrics: &str,
    cover_path: &str,
) -> Result<(), String> {
    validate_mp3_file(path)?;
    if !valid_metadata(title, artist, lyrics) {
        return Err("invalid metadata".into());
    }
    let source = Path::new(path);
    let parent = source.parent().ok_or_else(|| "MP3 parent directory missing".to_string())?;
    let timestamp = SystemTime::now().duration_since(UNIX_EPOCH)
        .map(|duration| duration.as_nanos()).unwrap_or(0);
    let counter = MP3_WRITE_COUNTER.fetch_add(1, Ordering::Relaxed);
    let temporary = parent.join(format!(".mono-edit-{timestamp}-{counter}.mp3"));
    if temporary.exists() { return Err("temporary MP3 path already exists".into()); }

    let result = (|| -> Result<(), String> {
        std::fs::copy(source, &temporary).map_err(|error| error.to_string())?;
        let temp_path = temporary.to_str().ok_or_else(|| "temporary path is not valid UTF-8".to_string())?;
        write_metadata(temp_path, title, artist, lyrics, cover_path)?;
        std::fs::File::open(&temporary)
            .and_then(|file| file.sync_all())
            .map_err(|error| error.to_string())?;

        // Android uses POSIX rename semantics: replacing the destination is atomic.
        // The original file remains intact until this final operation succeeds.
        std::fs::rename(&temporary, source).map_err(|error| error.to_string())?;
        if let Ok(directory) = std::fs::File::open(parent) {
            let _ = directory.sync_all();
        }
        Ok(())
    })();

    if temporary.exists() {
        let _ = std::fs::remove_file(&temporary);
    }
    result
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeWriteMetadataAtomic(
    mut env: JNIEnv,
    _object: JClass,
    path: JString,
    title: JString,
    artist: JString,
    lyrics: JString,
    cover_path: JString,
) -> jni::sys::jboolean {
    let path = match jstring_to_string(&mut env, &path) { Ok(value) => value, Err(_) => return 0 };
    let title = match jstring_to_string(&mut env, &title) { Ok(value) => value, Err(_) => return 0 };
    let artist = match jstring_to_string(&mut env, &artist) { Ok(value) => value, Err(_) => return 0 };
    let lyrics = match jstring_to_string(&mut env, &lyrics) { Ok(value) => value, Err(_) => return 0 };
    let cover = match jstring_to_string(&mut env, &cover_path) { Ok(value) => value, Err(_) => return 0 };
    if write_metadata_atomic(&path, &title, &artist, &lyrics, &cover).is_ok() { 1 } else { 0 }
}

#[cfg(test)]
mod atomic_metadata_write_tests {
    use super::{read_metadata, write_metadata_atomic};
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn test_track() -> (std::path::PathBuf, std::path::PathBuf) {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let directory = std::env::temp_dir().join(format!("mono-atomic-write-{unique}"));
        fs::create_dir_all(&directory).unwrap();
        let track = directory.join("track.mp3");
        fs::write(&track, b"original audio bytes").unwrap();
        (directory, track)
    }

    #[test]
    fn malformed_id3_header_is_not_treated_as_an_untagged_file() {
        let (directory, track) = test_track();
        fs::write(&track, b"ID3\\x04\\x00\\x00\\x00\\x00\\x10\\x00").unwrap();
        let original = fs::read(&track).unwrap();
        assert!(write_metadata_atomic(track.to_str().unwrap(), "Title", "Artist", "", "").is_err());
        assert_eq!(fs::read(&track).unwrap(), original);
        fs::remove_dir_all(directory).unwrap();
    }

    #[test]
    fn rejects_invalid_metadata_without_changing_original() {
        let (directory, track) = test_track();
        let original = fs::read(&track).unwrap();
        assert!(write_metadata_atomic(track.to_str().unwrap(), &"x".repeat(201), "", "", "").is_err());
        assert_eq!(fs::read(&track).unwrap(), original);
        assert_eq!(fs::read_dir(&directory).unwrap().count(), 1);
        fs::remove_dir_all(directory).unwrap();
    }

    #[test]
    fn replaces_track_only_after_metadata_write_succeeds() {
        let (directory, track) = test_track();
        write_metadata_atomic(track.to_str().unwrap(), "Edited title", "Artist", "Lyrics", "")
            .expect("atomic ID3 write should succeed");
        let metadata = read_metadata(track.to_str().unwrap()).unwrap();
        let parsed: serde_json::Value = serde_json::from_str(&metadata).unwrap();
        assert_eq!(parsed["title"], "Edited title");
        assert_eq!(parsed["artist"], "Artist");
        assert_eq!(parsed["lyrics"], "Lyrics");
        assert_eq!(fs::read_dir(&directory).unwrap().count(), 1);
        fs::remove_dir_all(directory).unwrap();
    }

    #[test]
    fn failed_cover_validation_preserves_original_file() {
        let (directory, track) = test_track();
        let original = fs::read(&track).unwrap();
        let cover = directory.join("too-large.jpg");
        fs::write(&cover, vec![0_u8; 5 * 1024 * 1024 + 1]).unwrap();
        assert!(write_metadata_atomic(
            track.to_str().unwrap(), "Title", "Artist", "", cover.to_str().unwrap()
        ).is_err());
        assert_eq!(fs::read(&track).unwrap(), original);
        assert_eq!(fs::read_dir(&directory).unwrap().count(), 2);
        fs::remove_dir_all(directory).unwrap();
    }
}


fn finalize_import(
    temporary_path: &str,
    target_path: &str,
    max_tracks: usize,
    max_track_bytes: u64,
    max_total_bytes: u64,
) -> Result<(), String> {
    if max_tracks == 0 || max_track_bytes == 0 || max_total_bytes == 0 {
        return Err("invalid import limits".into());
    }
    let temporary = Path::new(temporary_path);
    let target = Path::new(target_path);
    let temp_name = temporary.file_name().and_then(|name| name.to_str()).unwrap_or("");
    if !temp_name.starts_with("mono-import-") || !temp_name.ends_with(".part") {
        return Err("invalid import temporary file".into());
    }
    let parent = temporary.parent().ok_or_else(|| "import directory missing".to_string())?;
    let target_parent = target.parent().ok_or_else(|| "target directory missing".to_string())?;
    let canonical_parent = std::fs::canonicalize(parent).map_err(|error| error.to_string())?;
    let canonical_target_parent = std::fs::canonicalize(target_parent).map_err(|error| error.to_string())?;
    if canonical_parent != canonical_target_parent {
        return Err("import target must be in the same directory".into());
    }

    let temporary_metadata = std::fs::metadata(temporary).map_err(|error| error.to_string())?;
    if !temporary_metadata.is_file() || temporary_metadata.len() == 0
        || temporary_metadata.len() > max_track_bytes
    {
        return Err("imported track size is outside the allowed range".into());
    }
    if target.exists() { return Err("import target already exists".into()); }

    let mut existing_count = 0usize;
    let mut existing_bytes = 0u64;
    for entry in std::fs::read_dir(parent).map_err(|error| error.to_string())? {
        let entry = entry.map_err(|error| error.to_string())?;
        if entry.path() == temporary { continue; }
        let metadata = entry.metadata().map_err(|error| error.to_string())?;
        if !metadata.is_file() || metadata.len() == 0 { continue; }
        existing_count = existing_count.saturating_add(1);
        existing_bytes = existing_bytes.saturating_add(metadata.len());
    }
    if existing_count >= max_tracks {
        return Err("library track limit reached".into());
    }
    if existing_bytes.saturating_add(temporary_metadata.len()) > max_total_bytes {
        return Err("library storage limit reached".into());
    }

    std::fs::File::open(temporary)
        .and_then(|file| file.sync_all())
        .map_err(|error| error.to_string())?;
    std::fs::rename(temporary, target).map_err(|error| error.to_string())?;
    if let Ok(directory) = std::fs::File::open(parent) {
        let _ = directory.sync_all();
    }
    Ok(())
}

#[no_mangle]
pub extern "system" fn Java_com_mono_music_RustMusicCore_nativeFinalizeImport(
    mut env: JNIEnv,
    _object: JClass,
    temporary_path: JString,
    target_path: JString,
    max_tracks: jni::sys::jint,
    max_track_bytes: jni::sys::jlong,
    max_total_bytes: jni::sys::jlong,
) -> jni::sys::jboolean {
    let temporary = match jstring_to_string(&mut env, &temporary_path) { Ok(value) => value, Err(_) => return 0 };
    let target = match jstring_to_string(&mut env, &target_path) { Ok(value) => value, Err(_) => return 0 };
    if max_tracks <= 0 || max_track_bytes <= 0 || max_total_bytes <= 0 { return 0; }
    if finalize_import(
        &temporary, &target, max_tracks as usize, max_track_bytes as u64, max_total_bytes as u64
    ).is_ok() { 1 } else { 0 }
}

#[cfg(test)]
mod import_finalization_tests {
    use super::finalize_import;
    use std::fs;
    use std::time::{SystemTime, UNIX_EPOCH};

    fn test_directory() -> std::path::PathBuf {
        let unique = SystemTime::now().duration_since(UNIX_EPOCH).unwrap().as_nanos();
        let directory = std::env::temp_dir().join(format!("mono-import-finalize-{unique}"));
        fs::create_dir_all(&directory).unwrap();
        directory
    }

    #[test]
    fn moves_complete_import_atomically_when_quotas_allow_it() {
        let directory = test_directory();
        let temporary = directory.join("mono-import-new.part");
        let target = directory.join("new-track.mp3");
        fs::write(&temporary, b"audio").unwrap();
        finalize_import(temporary.to_str().unwrap(), target.to_str().unwrap(), 10, 100, 100)
            .expect("valid import should be finalized");
        assert!(!temporary.exists());
        assert_eq!(fs::read(&target).unwrap(), b"audio");
        fs::remove_dir_all(directory).unwrap();
    }

    #[test]
    fn refuses_count_and_total_quota_without_moving_temporary_file() {
        let directory = test_directory();
        let existing = directory.join("existing.mp3");
        let temporary = directory.join("mono-import-new.part");
        let target = directory.join("new-track.mp3");
        fs::write(&existing, b"old").unwrap();
        fs::write(&temporary, b"new").unwrap();

        assert!(finalize_import(temporary.to_str().unwrap(), target.to_str().unwrap(), 1, 100, 100).is_err());
        assert!(finalize_import(temporary.to_str().unwrap(), target.to_str().unwrap(), 10, 100, 5).is_err());
        assert!(temporary.exists());
        assert!(!target.exists());
        fs::remove_dir_all(directory).unwrap();
    }

    #[test]
    fn refuses_wrong_temp_name_or_cross_directory_target() {
        let directory = test_directory();
        let other = test_directory();
        let temporary = directory.join("wrong-name.part");
        let target = other.join("new-track.mp3");
        fs::write(&temporary, b"audio").unwrap();
        assert!(finalize_import(temporary.to_str().unwrap(), target.to_str().unwrap(), 10, 100, 100).is_err());
        fs::remove_dir_all(directory).unwrap();
        fs::remove_dir_all(other).unwrap();
    }
}


#[cfg(feature = "whisper")]
mod whisper_jni;
