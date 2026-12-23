#[cfg(feature = "jni-bindings")]
use jni::objects::{JByteArray, JClass, JString};
#[cfg(feature = "jni-bindings")]
use jni::sys::jstring;
#[cfg(feature = "jni-bindings")]
use jni::JNIEnv;

#[cfg(feature = "jni-bindings")]
use std::sync::atomic::Ordering;

#[cfg(feature = "jni-bindings")]
use crate::{elf::parse_elf, metadata::parse_metadata, CANCEL_FLAG};

#[cfg(feature = "jni-bindings")]
fn to_jstring(env: &JNIEnv, value: String) -> jstring {
    env.new_string(value)
        .expect("Failed to allocate Java string")
        .into_raw()
}

#[cfg(feature = "jni-bindings")]
#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeEngineBridge_nativeEngineVersion(
    env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&env, format!("il2cpp_toolkit_engine/{}", env!("CARGO_PKG_VERSION")))
}

#[cfg(feature = "jni-bindings")]
#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeEngineBridge_nativeCancel(
    _env: JNIEnv,
    _class: JClass,
) {
    CANCEL_FLAG.store(true, Ordering::Relaxed);
}

#[cfg(feature = "jni-bindings")]
#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeEngineBridge_nativeInspectElfJson(
    mut env: JNIEnv,
    _class: JClass,
    bytes: JByteArray,
    file_name: JString,
) -> jstring {
    CANCEL_FLAG.store(false, Ordering::Relaxed);
    let data = match env.convert_byte_array(&bytes) {
        Ok(d) => d,
        Err(e) => return to_jstring(&env, format!(r#"{{"error":"JNI byte conversion failed: {e}"}}"#)),
    };
    let name: String = env.get_string(&file_name).map(|s| s.into()).unwrap_or_else(|_| "libil2cpp.so".into());
    let json = match parse_elf(&data, &name, &CANCEL_FLAG) {
        Ok(summary) => serde_json::to_string(&summary).unwrap_or_else(|e| format!(r#"{{"error":"{e}"}}"#)),
        Err(err) => serde_json::json!({ "error": err.to_string() }).to_string(),
    };
    to_jstring(&env, json)
}

#[cfg(feature = "jni-bindings")]
#[no_mangle]
pub extern "system" fn Java_com_example_engine_NativeEngineBridge_nativeInspectMetadataJson(
    mut env: JNIEnv,
    _class: JClass,
    bytes: JByteArray,
    file_name: JString,
) -> jstring {
    CANCEL_FLAG.store(false, Ordering::Relaxed);
    let data = match env.convert_byte_array(&bytes) {
        Ok(d) => d,
        Err(e) => return to_jstring(&env, format!(r#"{{"error":"JNI byte conversion failed: {e}"}}"#)),
    };
    let name: String = env.get_string(&file_name).map(|s| s.into()).unwrap_or_else(|_| "global-metadata.dat".into());
    let json = match parse_metadata(&data, &name, &CANCEL_FLAG) {
        Ok(summary) => serde_json::to_string(&summary).unwrap_or_else(|e| format!(r#"{{"error":"{e}"}}"#)),
        Err(err) => serde_json::json!({ "error": err.to_string() }).to_string(),
    };
    to_jstring(&env, json)
}
