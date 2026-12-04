// Le pont entre Kotlin (Whisper.kt) et whisper.cpp, sur le modèle de
// examples/whisper.android/lib/src/main/jni/whisper/jni.c de whisper.cpp.
//
// Deux différences voulues :
// - le texte des segments revient en octets UTF-8 bruts, décodés côté Kotlin :
//   NewStringUTF attend de l'UTF-8 « modifié » et fait échouer l'application
//   si whisper coupe un caractère multi-octets entre deux jetons ;
// - l'abandon passe par un drapeau C, pas par un appel à Java : whisper.cpp
//   lit son rappel d'abandon depuis ses fils de calcul, où JNIEnv n'est pas
//   utilisable.

#include <android/log.h>
#include <jni.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <string.h>
#include "whisper.h"

static atomic_bool annule = false;

// whisper.cpp et ggml écrivent sur stderr, qu'Android jette : on les envoie
// dans logcat (étiquette « whisper »), pour savoir pourquoi un modèle ne se
// charge pas sur un téléphone donné.
static void vers_logcat(enum ggml_log_level niveau, const char *texte, void *donnees) {
    (void) donnees;
    int priorite = niveau == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR
                 : niveau == GGML_LOG_LEVEL_WARN ? ANDROID_LOG_WARN
                 : niveau == GGML_LOG_LEVEL_DEBUG ? ANDROID_LOG_DEBUG
                 : ANDROID_LOG_INFO;
    __android_log_write(priorite, "whisper", texte);
}

struct suivi {
    JNIEnv *env;
    jobject objet;
    jmethodID progres;
};

// Appelé par whisper_full sur le fil qui l'a lancé : JNIEnv y est valable.
static void sur_progres(struct whisper_context *ctx, struct whisper_state *etat, int progres, void *donnees) {
    (void) ctx;
    (void) etat;
    struct suivi *s = donnees;
    (*s->env)->CallVoidMethod(s->env, s->objet, s->progres, (jint) progres);
}

static bool sur_abandon(void *donnees) {
    (void) donnees;
    return atomic_load(&annule);
}

JNIEXPORT jlong JNICALL
Java_io_github_nico579_magneto_Whisper_charger(JNIEnv *env, jclass classe, jstring chemin) {
    (void) classe;
    whisper_log_set(vers_logcat, NULL);
    const char *c = (*env)->GetStringUTFChars(env, chemin, NULL);
    struct whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    struct whisper_context *ctx = whisper_init_from_file_with_params(c, params);
    (*env)->ReleaseStringUTFChars(env, chemin, c);
    return (jlong) (intptr_t) ctx;
}

JNIEXPORT void JNICALL
Java_io_github_nico579_magneto_Whisper_liberer(JNIEnv *env, jclass classe, jlong ctx) {
    (void) env;
    (void) classe;
    whisper_free((struct whisper_context *) (intptr_t) ctx);
}

JNIEXPORT void JNICALL
Java_io_github_nico579_magneto_Whisper_annuler(JNIEnv *env, jclass classe, jboolean oui) {
    (void) env;
    (void) classe;
    atomic_store(&annule, oui == JNI_TRUE);
}

// 0 : réussi ; -1 : abandonné ; autre : échec de whisper_full.
JNIEXPORT jint JNICALL
Java_io_github_nico579_magneto_Whisper_transcrire(JNIEnv *env, jclass classe, jlong ctx, jfloatArray audio,
                                                    jstring langue, jint fils, jobject suivi) {
    (void) classe;
    struct whisper_context *contexte = (struct whisper_context *) (intptr_t) ctx;
    const char *l = (*env)->GetStringUTFChars(env, langue, NULL);
    // Une langue que whisper ne connaît pas : il la détecte lui-même.
    const char *langue_whisper = whisper_lang_id(l) >= 0 ? l : "auto";

    struct suivi s = {
        .env = env,
        .objet = suivi,
        .progres = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, suivi), "progres", "(I)V"),
    };

    struct whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.print_realtime = false;
    p.print_progress = false;
    p.print_timestamps = false;
    p.print_special = false;
    p.translate = false;
    p.language = langue_whisper;
    p.n_threads = fils;
    p.no_context = true;
    p.single_segment = false;
    p.progress_callback = sur_progres;
    p.progress_callback_user_data = &s;
    p.abort_callback = sur_abandon;
    p.abort_callback_user_data = NULL;

    jfloat *echantillons = (*env)->GetFloatArrayElements(env, audio, NULL);
    jsize n = (*env)->GetArrayLength(env, audio);
    int r = whisper_full(contexte, p, echantillons, n);
    (*env)->ReleaseFloatArrayElements(env, audio, echantillons, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, langue, l);
    if (atomic_load(&annule)) return -1;
    return r;
}

JNIEXPORT jint JNICALL
Java_io_github_nico579_magneto_Whisper_segments(JNIEnv *env, jclass classe, jlong ctx) {
    (void) env;
    (void) classe;
    return whisper_full_n_segments((struct whisper_context *) (intptr_t) ctx);
}

JNIEXPORT jbyteArray JNICALL
Java_io_github_nico579_magneto_Whisper_texte(JNIEnv *env, jclass classe, jlong ctx, jint i) {
    (void) classe;
    const char *t = whisper_full_get_segment_text((struct whisper_context *) (intptr_t) ctx, i);
    jsize n = (jsize) strlen(t);
    jbyteArray octets = (*env)->NewByteArray(env, n);
    (*env)->SetByteArrayRegion(env, octets, 0, n, (const jbyte *) t);
    return octets;
}
