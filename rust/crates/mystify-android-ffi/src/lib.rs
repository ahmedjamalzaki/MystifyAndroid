use mystify_core::catalog::{self, AlbumPage, ArtistPage, Card, EntityKind, HomeData, LibraryItem, LibraryKind, PlaylistPage, SearchData, Track};
use mystify_core::lyrics::{LyricLine, Lyrics};
use mystify_core::readings;
use mystify_core::{login, ApiClient, AudioCache, AuthSession, Pathfinder, SpClient, SpotifyError};
use mystify_player::{EqConfig, EqEffect, Player, PlayerCommand, RepeatMode, ShuffleMode, Spectrum, UpcomingSource, PRO_FREQ};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

uniffi::setup_scaffolding!();

#[cfg(target_os = "android")]
mod android_ctx {
    use jni::objects::{GlobalRef, JClass, JObject};
    use jni::JNIEnv;
    use std::sync::OnceLock;

    static APP_CONTEXT: OnceLock<GlobalRef> = OnceLock::new();

    #[no_mangle]
    pub extern "system" fn Java_com_mystify_android_core_rust_MystifyRustBridge_nativeInitAndroidContext(
        env: JNIEnv,
        _class: JClass,
        context: JObject,
    ) {
        if APP_CONTEXT.get().is_some() {
            return;
        }
        let Ok(vm) = env.get_java_vm() else {
            return;
        };
        let Ok(global_ctx) = env.new_global_ref(context) else {
            return;
        };
        let ctx_ptr = global_ctx.as_raw().cast();
        if APP_CONTEXT.set(global_ctx).is_ok() {
            // SAFETY: Both pointers come from the active Android process JVM and a pinned GlobalRef
            // kept alive for the entire process lifetime inside `APP_CONTEXT`.
            unsafe {
                ndk_context::initialize_android_context(vm.get_java_vm_pointer().cast(), ctx_ptr);
            }
        }
    }
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MystifyFfiError {
    #[error("{message}")]
    Message { message: String },
}

impl From<SpotifyError> for MystifyFfiError {
    fn from(value: SpotifyError) -> Self {
        Self::Message {
            message: value.to_string(),
        }
    }
}

impl MystifyFfiError {
    fn msg(message: impl Into<String>) -> Self {
        Self::Message {
            message: message.into(),
        }
    }
}

#[derive(Clone, Copy, Debug, uniffi::Enum)]
pub enum FfiDevicePollStatus {
    Pending,
    SlowDown,
    Approved,
    Expired,
    Denied,
}

#[derive(Clone, Copy, Debug, uniffi::Enum)]
pub enum FfiShuffleMode {
    Random,
    Balanced,
    Fresh,
}

impl From<FfiShuffleMode> for ShuffleMode {
    fn from(value: FfiShuffleMode) -> Self {
        match value {
            FfiShuffleMode::Random => ShuffleMode::Random,
            FfiShuffleMode::Balanced => ShuffleMode::Balanced,
            FfiShuffleMode::Fresh => ShuffleMode::Fresh,
        }
    }
}

#[derive(Clone, Copy, Debug, uniffi::Enum)]
pub enum FfiRepeatMode {
    Off,
    Context,
    Track,
}

impl From<RepeatMode> for FfiRepeatMode {
    fn from(value: RepeatMode) -> Self {
        match value {
            RepeatMode::Off => FfiRepeatMode::Off,
            RepeatMode::Context => FfiRepeatMode::Context,
            RepeatMode::Track => FfiRepeatMode::Track,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiDeviceCode {
    pub device_code: String,
    pub user_code: String,
    pub verification_uri: String,
    pub verification_uri_complete: String,
    pub expires_in: u64,
    pub interval: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiTrack {
    pub uri: String,
    pub title: String,
    pub artist_names: String,
    pub album_uri: String,
    pub album_name: String,
    pub cover_url: String,
    pub duration_ms: u64,
    pub playable: bool,
    pub explicit: bool,
    pub track_number: u32,
    pub disc_number: u32,
}

impl From<&Track> for FfiTrack {
    fn from(t: &Track) -> Self {
        Self {
            uri: t.uri.clone(),
            title: t.title.clone(),
            artist_names: t.artist_names.clone(),
            album_uri: t.album.as_ref().map(|a| a.uri.clone()).unwrap_or_default(),
            album_name: t.album.as_ref().map(|a| a.name.clone()).unwrap_or_default(),
            cover_url: t.art.pick(640).unwrap_or_default(),
            duration_ms: t.duration_ms,
            playable: t.playable,
            explicit: t.explicit,
            track_number: t.track_number,
            disc_number: t.disc_number,
        }
    }
}

impl From<FfiTrack> for Track {
    fn from(t: FfiTrack) -> Self {
        let artists = if t.artist_names.is_empty() {
            Vec::new()
        } else {
            t.artist_names
                .split(',')
                .map(|name| catalog::ArtistRef {
                    uri: String::new(),
                    name: name.trim().to_string(),
                })
                .collect()
        };
        let album = if t.album_uri.is_empty() && t.album_name.is_empty() {
            None
        } else {
            Some(catalog::AlbumRef {
                uri: t.album_uri,
                name: t.album_name,
            })
        };
        let art = if t.cover_url.is_empty() {
            catalog::ImageSet::default()
        } else {
            catalog::ImageSet {
                sources: vec![catalog::ImageSource {
                    url: t.cover_url,
                    width: Some(640),
                    height: Some(640),
                }],
            }
        };
        Track {
            uri: t.uri,
            title: t.title,
            artists,
            artist_names: t.artist_names,
            album,
            duration_ms: t.duration_ms,
            art,
            playable: t.playable,
            explicit: t.explicit,
            track_number: t.track_number,
            disc_number: t.disc_number,
            ..Track::default()
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiCard {
    pub uri: String,
    pub kind: String,
    pub title: String,
    pub subtitle: String,
    pub cover_url: String,
    pub is_round: bool,
    pub track: Option<FfiTrack>,
}

impl From<&Card> for FfiCard {
    fn from(c: &Card) -> Self {
        let kind = match c.kind {
            EntityKind::Album => "album",
            EntityKind::Playlist => "playlist",
            EntityKind::Artist => "artist",
            EntityKind::Track => "track",
            EntityKind::Other => "other",
        };
        Self {
            uri: c.uri.clone(),
            kind: kind.to_string(),
            title: c.title.clone(),
            subtitle: c.subtitle.clone(),
            cover_url: c.art.pick(320).unwrap_or_default(),
            is_round: c.round,
            track: c.track.as_ref().map(FfiTrack::from),
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiHomeSection {
    pub uri: String,
    pub title: String,
    pub subtitle: String,
    pub cards: Vec<FfiCard>,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiHomeData {
    pub greeting: String,
    pub sections: Vec<FfiHomeSection>,
}

impl From<&HomeData> for FfiHomeData {
    fn from(h: &HomeData) -> Self {
        Self {
            greeting: h.greeting.clone(),
            sections: h
                .sections
                .iter()
                .map(|s| FfiHomeSection {
                    uri: s.uri.clone(),
                    title: s.title.clone(),
                    subtitle: s.subtitle.clone(),
                    cards: s.cards.iter().map(FfiCard::from).collect(),
                })
                .collect(),
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiLibraryItem {
    pub uri: String,
    pub kind: String,
    pub name: String,
    pub subtitle: String,
    pub cover_url: String,
    pub pinned: bool,
    pub count: Option<u64>,
}

impl From<&LibraryItem> for FfiLibraryItem {
    fn from(i: &LibraryItem) -> Self {
        let kind = match i.kind {
            LibraryKind::LikedSongs => "liked_songs",
            LibraryKind::YourEpisodes => "your_episodes",
            LibraryKind::Playlist => "playlist",
            LibraryKind::Artist => "artist",
            LibraryKind::Album => "album",
            LibraryKind::Show => "show",
            LibraryKind::Audiobook => "audiobook",
            LibraryKind::Episode => "episode",
            LibraryKind::Folder => "folder",
            LibraryKind::Other => "other",
        };
        Self {
            uri: i.uri.clone(),
            kind: kind.to_string(),
            name: i.name.clone(),
            subtitle: i.subtitle.clone(),
            cover_url: i.art.pick(320).unwrap_or_default(),
            pinned: i.pinned,
            count: i.count,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiSearchData {
    pub query: String,
    pub tracks: Vec<FfiTrack>,
    pub albums: Vec<FfiCard>,
    pub artists: Vec<FfiCard>,
    pub playlists: Vec<FfiCard>,
}

impl From<&SearchData> for FfiSearchData {
    fn from(s: &SearchData) -> Self {
        Self {
            query: s.query.clone(),
            tracks: s.tracks.iter().map(FfiTrack::from).collect(),
            albums: s.albums.iter().map(FfiCard::from).collect(),
            artists: s.artists.iter().map(FfiCard::from).collect(),
            playlists: s.playlists.iter().map(FfiCard::from).collect(),
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiPlaylistPage {
    pub uri: String,
    pub title: String,
    pub description: String,
    pub owner: String,
    pub cover_url: String,
    pub tracks: Vec<FfiTrack>,
    pub total_tracks: u64,
    pub total_ms: u64,
}

impl From<&PlaylistPage> for FfiPlaylistPage {
    fn from(p: &PlaylistPage) -> Self {
        Self {
            uri: p.uri.clone(),
            title: p.title.clone(),
            description: p.description.clone(),
            owner: p.owner.clone(),
            cover_url: p.art.pick(640).unwrap_or_default(),
            tracks: p.tracks.iter().map(FfiTrack::from).collect(),
            total_tracks: p.total_tracks,
            total_ms: p.total_ms,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiAlbumPage {
    pub uri: String,
    pub title: String,
    pub artist_names: String,
    pub cover_url: String,
    pub year: String,
    pub album_type: String,
    pub tracks: Vec<FfiTrack>,
    pub total_ms: u64,
}

impl From<&AlbumPage> for FfiAlbumPage {
    fn from(a: &AlbumPage) -> Self {
        Self {
            uri: a.uri.clone(),
            title: a.title.clone(),
            artist_names: a.artist_names.clone(),
            cover_url: a.art.pick(640).unwrap_or_default(),
            year: a.year.clone(),
            album_type: a.album_type.clone(),
            tracks: a.tracks.iter().map(FfiTrack::from).collect(),
            total_ms: a.total_ms,
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiArtistPage {
    pub uri: String,
    pub name: String,
    pub bio: String,
    pub monthly_listeners: u64,
    pub followers: u64,
    pub cover_url: String,
    pub top_tracks: Vec<FfiTrack>,
    pub albums: Vec<FfiCard>,
    pub singles: Vec<FfiCard>,
}

impl From<&ArtistPage> for FfiArtistPage {
    fn from(a: &ArtistPage) -> Self {
        Self {
            uri: a.uri.clone(),
            name: a.name.clone(),
            bio: a.bio.clone(),
            monthly_listeners: a.monthly_listeners,
            followers: a.followers,
            cover_url: a.art.pick(640).unwrap_or_default(),
            top_tracks: a.top_tracks.iter().map(FfiTrack::from).collect(),
            albums: a.albums.iter().map(FfiCard::from).collect(),
            singles: a.singles.iter().map(FfiCard::from).collect(),
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiUpcomingItem {
    /// "user_queue" | "context" | "autoplay"
    pub tier: String,
    pub source_index: u32,
    pub track: FfiTrack,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiSessionInfo {
    pub label: String,
    pub track: FfiTrack,
    pub position_ms: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiPlayerState {
    pub signed_in: bool,
    pub username: String,
    pub now_playing: Option<FfiTrack>,
    pub context_uri: String,
    pub context_label: String,
    pub shuffle: bool,
    pub repeat_mode: FfiRepeatMode,
    pub audio_loading: bool,
    pub playing: bool,
    pub paused: bool,
    pub mixing: bool,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub volume: f32,
    pub error: Option<String>,
    pub format_label: String,
    pub audio_backend: String,
    pub can_undo: bool,
    pub queued_count: u32,
    pub queued_duration_ms: u64,
    pub upcoming: Vec<FfiUpcomingItem>,
    pub sessions: Vec<FfiSessionInfo>,
}

impl Default for FfiPlayerState {
    fn default() -> Self {
        Self {
            signed_in: false,
            username: String::new(),
            now_playing: None,
            context_uri: String::new(),
            context_label: String::new(),
            shuffle: false,
            repeat_mode: FfiRepeatMode::Off,
            audio_loading: false,
            playing: false,
            paused: false,
            mixing: false,
            position_ms: 0,
            duration_ms: 0,
            volume: 0.8,
            error: None,
            format_label: String::new(),
            audio_backend: String::new(),
            can_undo: false,
            queued_count: 0,
            queued_duration_ms: 0,
            upcoming: Vec::new(),
            sessions: Vec::new(),
        }
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiEqConfig {
    pub enabled: bool,
    /// Exactly 12 gains in dB (-6.0..=+6.0).
    pub gains_db: Vec<f32>,
    /// None enables automatic headroom preamp.
    pub preamp_db: Option<f32>,
    /// Index into Mystify's 8 effects (0=None, 1=Underwater, 2=Wave, 3=LoFi, 4=Telephone, 5=Echo, 6=Chorus, 7=Reverb).
    pub effect_index: u32,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiLyricLine {
    pub start_ms: u64,
    pub end_ms: Option<u64>,
    pub words: String,
    pub romanized: String,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct FfiLyrics {
    pub sync_type: String,
    pub provider: String,
    pub is_rtl: bool,
    pub lines: Vec<FfiLyricLine>,
}

struct ActiveClient {
    session: AuthSession,
    api: ApiClient,
    pf: Pathfinder,
    sp: SpClient,
    player: Player,
    username: String,
}

struct InnerState {
    active: Option<ActiveClient>,
    spectrum: Spectrum,
    levels: Vec<f32>,
}

#[derive(uniffi::Object)]
pub struct MystifyEngine {
    rt: tokio::runtime::Runtime,
    inner: Mutex<InnerState>,
}

fn build_active_client(session: AuthSession, cache_dir: PathBuf) -> ActiveClient {
    let api = ApiClient::from_session(&session);
    let pf = Pathfinder::new(api.clone());
    let sp = SpClient::new(api.clone());
    let cache = AudioCache::new(cache_dir, 512 * 1024 * 1024);
    let player = Player::spawn_with(session.clone(), cache);
    let username = session.username().unwrap_or_default();
    ActiveClient {
        session,
        api,
        pf,
        sp,
        player,
        username,
    }
}

fn build_log_edges(bar_count: usize) -> Vec<f32> {
    let min_hz = 24.0_f32;
    let max_hz = 18_000.0_f32;
    let ratio = (max_hz / min_hz).ln();
    (0..=bar_count)
        .map(|i| min_hz * (ratio * i as f32 / bar_count as f32).exp())
        .collect()
}

fn convert_lyrics(l: Lyrics, include_romanization: bool) -> FfiLyrics {
    let readings_vec = if include_romanization {
        let texts: Vec<String> = l.lines.iter().map(|line| line.words.clone()).collect();
        if readings::wanted(texts.iter().map(String::as_str)).1 {
            readings::read(&texts)
        } else {
            Vec::new()
        }
    } else {
        Vec::new()
    };

    let lines = l
        .lines
        .into_iter()
        .enumerate()
        .map(|(i, line): (usize, LyricLine)| {
            let romanized = readings_vec
                .get(i)
                .map(|r| r.roman.clone())
                .unwrap_or_default();
            FfiLyricLine {
                start_ms: line.start_ms,
                end_ms: line.end_ms,
                words: line.words,
                romanized,
            }
        })
        .collect();

    FfiLyrics {
        sync_type: l.sync_type,
        provider: l
            .provider_display_name
            .or(l.provider)
            .unwrap_or_default(),
        is_rtl: l.is_rtl,
        lines,
    }
}

#[uniffi::export]
impl MystifyEngine {
    #[uniffi::constructor]
    pub fn new(data_dir: String) -> Result<Arc<Self>, MystifyFfiError> {
        mystify_core::user_data::set_data_dir(PathBuf::from(data_dir));
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(4)
            .build()
            .map_err(|e| MystifyFfiError::msg(format!("tokio runtime: {e}")))?;

        Ok(Arc::new(Self {
            rt,
            inner: Mutex::new(InnerState {
                active: None,
                spectrum: Spectrum::default(),
                levels: vec![0.0; 28],
            }),
        }))
    }

    pub fn has_stored_session(&self) -> bool {
        login::load_stored_session().is_some()
    }

    pub fn restore_session(&self) -> Result<String, MystifyFfiError> {
        let session = self.rt.block_on(AuthSession::from_default())?;
        let cache_dir = mystify_core::user_data::data_dir().join("cache");
        let client = build_active_client(session, cache_dir);
        let username = client.username.clone();
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active = Some(client);
        Ok(username)
    }

    pub fn start_device_login(&self) -> Result<FfiDeviceCode, MystifyFfiError> {
        let code = self
            .rt
            .block_on(login::start_device_login(login::DEFAULT_SCOPES))?;
        Ok(FfiDeviceCode {
            device_code: code.device_code,
            user_code: code.user_code,
            verification_uri: code.verification_uri,
            verification_uri_complete: code.verification_uri_complete,
            expires_in: code.expires_in,
            interval: code.interval,
        })
    }

    pub fn poll_device_login(
        &self,
        device_code: String,
    ) -> Result<FfiDevicePollStatus, MystifyFfiError> {
        let poll = self.rt.block_on(login::poll_device_token(&device_code))?;
        match poll {
            login::DevicePoll::Pending => Ok(FfiDevicePollStatus::Pending),
            login::DevicePoll::SlowDown => Ok(FfiDevicePollStatus::SlowDown),
            login::DevicePoll::Expired => Ok(FfiDevicePollStatus::Expired),
            login::DevicePoll::Denied => Ok(FfiDevicePollStatus::Denied),
            login::DevicePoll::Approved(mut stored) => {
                let username = self
                    .rt
                    .block_on(login::fetch_current_username(&stored.access_token));
                if let Some(u) = username {
                    stored.username = Some(u);
                }
                login::save_stored_session(&stored)?;
                let session = self.rt.block_on(AuthSession::from_default())?;
                let cache_dir = mystify_core::user_data::data_dir().join("cache");
                let client = build_active_client(session, cache_dir);
                self.inner
                    .lock()
                    .unwrap_or_else(|e| e.into_inner())
                    .active = Some(client);
                Ok(FfiDevicePollStatus::Approved)
            }
        }
    }

    pub fn logout(&self) -> Result<(), MystifyFfiError> {
        let mut guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(client) = guard.active.take() {
            client.player.stop();
        }
        login::logout()?;
        Ok(())
    }

    pub fn load_home(&self) -> Result<FfiHomeData, MystifyFfiError> {
        let pf = self.pf()?;
        let data = self.rt.block_on(catalog::load_home(&pf, ""))?;
        Ok(FfiHomeData::from(&data))
    }

    pub fn load_library(&self) -> Result<Vec<FfiLibraryItem>, MystifyFfiError> {
        let (pf, username) = self.pf_and_user()?;
        let viewer = if username.is_empty() {
            None
        } else {
            Some(username.as_str())
        };
        let lib = self.rt.block_on(catalog::load_library_v3(&pf, viewer))?;
        Ok(lib.items.iter().map(FfiLibraryItem::from).collect())
    }

    pub fn load_liked_songs(&self) -> Result<FfiPlaylistPage, MystifyFfiError> {
        let (sp, api, username) = self.sp_api_user()?;
        let viewer = if username.is_empty() {
            None
        } else {
            Some(username.as_str())
        };
        let page = self
            .rt
            .block_on(catalog::load_liked_songs_for(&sp, &api, viewer))?;
        Ok(FfiPlaylistPage::from(&page))
    }

    pub fn load_playlist(&self, uri: String) -> Result<FfiPlaylistPage, MystifyFfiError> {
        let (sp, api, username) = self.sp_api_user()?;
        let viewer = if username.is_empty() {
            None
        } else {
            Some(username.as_str())
        };
        let page = self
            .rt
            .block_on(catalog::load_playlist_for(&sp, &api, &uri, viewer))?;
        Ok(FfiPlaylistPage::from(&page))
    }

    pub fn load_album(&self, uri: String) -> Result<FfiAlbumPage, MystifyFfiError> {
        let pf = self.pf()?;
        let page = self.rt.block_on(catalog::load_album(&pf, &uri))?;
        Ok(FfiAlbumPage::from(&page))
    }

    pub fn load_artist(&self, uri: String) -> Result<FfiArtistPage, MystifyFfiError> {
        let pf = self.pf()?;
        let page = self.rt.block_on(catalog::load_artist(&pf, &uri))?;
        Ok(FfiArtistPage::from(&page))
    }

    pub fn search(&self, query: String) -> Result<FfiSearchData, MystifyFfiError> {
        let pf = self.pf()?;
        let data = self.rt.block_on(catalog::load_search(&pf, &query))?;
        Ok(FfiSearchData::from(&data))
    }

    pub fn load_lyrics(
        &self,
        track_uri: String,
        include_romanization: bool,
    ) -> Result<FfiLyrics, MystifyFfiError> {
        let api = self.api()?;
        let lyrics = self
            .rt
            .block_on(mystify_core::lyrics::load_lyrics(&api, &track_uri))?;
        Ok(convert_lyrics(lyrics, include_romanization))
    }

    pub fn like_track(&self, uri: String, liked: bool) -> Result<(), MystifyFfiError> {
        let api = self.api()?;
        let uris = [uri];
        if liked {
            self.rt
                .block_on(mystify_core::actions::like_tracks(&api, &uris))?;
        } else {
            self.rt
                .block_on(mystify_core::actions::unlike_tracks(&api, &uris))?;
        }
        Ok(())
    }

    pub fn play_context(
        &self,
        label: String,
        uri: String,
        tracks: Vec<FfiTrack>,
        start_index: u32,
    ) -> Result<(), MystifyFfiError> {
        let player = self.player()?;
        let core_tracks: Vec<Track> = tracks.into_iter().map(Track::from).collect();
        player.play_context(label, uri, core_tracks, start_index as usize);
        Ok(())
    }

    pub fn play_once(&self, track: FfiTrack) -> Result<(), MystifyFfiError> {
        self.player()?
            .send(PlayerCommand::PlayOnce(Track::from(track)));
        Ok(())
    }

    pub fn toggle_pause(&self) -> Result<(), MystifyFfiError> {
        self.player()?.toggle_pause();
        Ok(())
    }

    pub fn set_paused(&self, paused: bool) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::SetPaused(paused));
        Ok(())
    }

    pub fn next(&self) -> Result<(), MystifyFfiError> {
        self.player()?.next();
        Ok(())
    }

    pub fn previous(&self) -> Result<(), MystifyFfiError> {
        self.player()?.previous();
        Ok(())
    }

    pub fn seek_ms(&self, position_ms: u64) -> Result<(), MystifyFfiError> {
        self.player()?.seek_ms(position_ms);
        Ok(())
    }

    pub fn set_shuffle(&self, enabled: bool) -> Result<(), MystifyFfiError> {
        self.player()?.set_shuffle(enabled);
        Ok(())
    }

    pub fn set_shuffle_mode(&self, mode: FfiShuffleMode) -> Result<(), MystifyFfiError> {
        self.player()?
            .send(PlayerCommand::SetShuffleMode(ShuffleMode::from(mode)));
        Ok(())
    }

    pub fn cycle_repeat(&self) -> Result<(), MystifyFfiError> {
        self.player()?.cycle_repeat();
        Ok(())
    }

    pub fn set_volume(&self, volume: f32) -> Result<(), MystifyFfiError> {
        self.player()?.set_volume(volume);
        Ok(())
    }

    pub fn set_transitions(
        &self,
        gapless: bool,
        crossfade_ms: u64,
        smart_crossfade: bool,
    ) -> Result<(), MystifyFfiError> {
        let player = self.player()?;
        player.send(PlayerCommand::SetTransitions {
            gapless,
            crossfade_ms,
        });
        player.send(PlayerCommand::SetSmartCrossfade(smart_crossfade));
        Ok(())
    }

    pub fn add_to_queue(&self, track: FfiTrack) -> Result<(), MystifyFfiError> {
        self.player()?.add_to_queue(Track::from(track));
        Ok(())
    }

    pub fn play_next(&self, track: FfiTrack) -> Result<(), MystifyFfiError> {
        self.player()?.play_next(Track::from(track));
        Ok(())
    }

    pub fn play_upcoming(&self, index: u32) -> Result<(), MystifyFfiError> {
        self.player()?.play_upcoming(index as usize);
        Ok(())
    }

    pub fn move_upcoming(&self, from_index: u32, to_index: u32) -> Result<(), MystifyFfiError> {
        self.player()?
            .move_upcoming(from_index as usize, to_index as usize);
        Ok(())
    }

    pub fn remove_upcoming(&self, tier: String, source_index: u32) -> Result<(), MystifyFfiError> {
        let source = match tier.as_str() {
            "user_queue" => UpcomingSource::UserQueue(source_index as usize),
            "context" => UpcomingSource::Context(source_index as usize),
            "autoplay" => UpcomingSource::Autoplay(source_index as usize),
            _ => return Err(MystifyFfiError::msg(format!("unknown queue tier: {tier}"))),
        };
        self.player()?.send(PlayerCommand::RemoveUpcoming(source));
        Ok(())
    }

    pub fn clear_upcoming(&self) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::ClearUpcoming);
        Ok(())
    }

    pub fn undo(&self) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::Undo);
        Ok(())
    }

    pub fn resume_session(&self, index: u32) -> Result<(), MystifyFfiError> {
        self.player()?
            .send(PlayerCommand::ResumeSession(index as usize));
        Ok(())
    }

    pub fn set_snoozes(&self, entries: HashMap<String, u64>) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::SetSnoozes(entries));
        Ok(())
    }

    pub fn set_recent_tracks(&self, uris: Vec<String>) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::SetRecentTracks(uris));
        Ok(())
    }

    pub fn set_sleep_gain(&self, gain: f32) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::SetSleepGain(gain));
        Ok(())
    }

    pub fn sleep_at_end(&self, enabled: bool) -> Result<(), MystifyFfiError> {
        self.player()?.send(PlayerCommand::SleepAtEnd(enabled));
        Ok(())
    }

    pub fn configure_eq(&self, config: FfiEqConfig) -> Result<(), MystifyFfiError> {
        let mut gains = [0.0f32; 12];
        for (i, slot) in gains.iter_mut().enumerate() {
            *slot = config.gains_db.get(i).copied().unwrap_or(0.0);
        }
        let eq_cfg = EqConfig {
            enabled: config.enabled,
            gains,
            preamp: config.preamp_db,
            effect: EqEffect::from_index(config.effect_index as usize),
        };
        self.player()?.equalizer().configure(eq_cfg);
        Ok(())
    }

    pub fn eq_frequencies_hz(&self) -> Vec<f32> {
        PRO_FREQ.to_vec()
    }

    pub fn set_normalization_lufs(&self, target_lufs: Option<f32>) -> Result<(), MystifyFfiError> {
        self.player()?.set_level(target_lufs);
        Ok(())
    }

    pub fn read_spectrum_bars(&self, bar_count: u32) -> Vec<f32> {
        let count = bar_count.clamp(4, 128) as usize;
        let mut guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let Some(player) = guard.active.as_ref().map(|c| c.player.clone()) else {
            return vec![0.0; count];
        };
        if guard.levels.len() != count {
            guard.levels.resize(count, 0.0);
        }
        let edges = build_log_edges(count);
        let InnerState {
            spectrum, levels, ..
        } = &mut *guard;
        spectrum.read(player.equalizer(), &edges, levels);
        levels.clone()
    }

    pub fn get_player_state(&self) -> FfiPlayerState {
        let guard = self.inner.lock().unwrap_or_else(|e| e.into_inner());
        let Some(client) = &guard.active else {
            return FfiPlayerState::default();
        };
        let s = client.player.snapshot();
        let upcoming = s
            .upcoming
            .iter()
            .map(|item| {
                let (tier, source_index) = match item.source {
                    UpcomingSource::UserQueue(i) => ("user_queue", i as u32),
                    UpcomingSource::Context(i) => ("context", i as u32),
                    UpcomingSource::Autoplay(i) => ("autoplay", i as u32),
                };
                FfiUpcomingItem {
                    tier: tier.to_string(),
                    source_index,
                    track: FfiTrack::from(&item.track),
                }
            })
            .collect();
        let sessions = s
            .sessions
            .iter()
            .map(|sess| FfiSessionInfo {
                label: sess.label.clone(),
                track: FfiTrack::from(&sess.track),
                position_ms: sess.position_ms,
            })
            .collect();
        FfiPlayerState {
            signed_in: true,
            username: client
                .session
                .username()
                .unwrap_or_else(|| client.username.clone()),
            now_playing: s.now_playing.as_ref().map(FfiTrack::from),
            context_uri: s.context_uri.clone(),
            context_label: s.context_label.clone(),
            shuffle: s.shuffle,
            repeat_mode: FfiRepeatMode::from(s.repeat),
            audio_loading: s.audio_loading,
            playing: s.playing,
            paused: s.paused,
            mixing: s.mixing,
            position_ms: s.position_ms,
            duration_ms: s.duration_ms,
            volume: s.volume,
            error: s.error.clone(),
            format_label: s.format_label.clone(),
            audio_backend: s.audio_backend.to_string(),
            can_undo: s.can_undo,
            queued_count: s.queued_count as u32,
            queued_duration_ms: s.queued_duration_ms,
            upcoming,
            sessions,
        }
    }
}

impl MystifyEngine {
    fn player(&self) -> Result<Player, MystifyFfiError> {
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active
            .as_ref()
            .map(|c| c.player.clone())
            .ok_or_else(|| MystifyFfiError::msg("Not signed in to Spotify"))
    }

    fn api(&self) -> Result<ApiClient, MystifyFfiError> {
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active
            .as_ref()
            .map(|c| c.api.clone())
            .ok_or_else(|| MystifyFfiError::msg("Not signed in to Spotify"))
    }

    fn pf(&self) -> Result<Pathfinder, MystifyFfiError> {
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active
            .as_ref()
            .map(|c| c.pf.clone())
            .ok_or_else(|| MystifyFfiError::msg("Not signed in to Spotify"))
    }

    fn pf_and_user(&self) -> Result<(Pathfinder, String), MystifyFfiError> {
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active
            .as_ref()
            .map(|c| (c.pf.clone(), c.session.username().unwrap_or_else(|| c.username.clone())))
            .ok_or_else(|| MystifyFfiError::msg("Not signed in to Spotify"))
    }

    fn sp_api_user(&self) -> Result<(SpClient, ApiClient, String), MystifyFfiError> {
        self.inner
            .lock()
            .unwrap_or_else(|e| e.into_inner())
            .active
            .as_ref()
            .map(|c| {
                (
                    c.sp.clone(),
                    c.api.clone(),
                    c.session.username().unwrap_or_else(|| c.username.clone()),
                )
            })
            .ok_or_else(|| MystifyFfiError::msg("Not signed in to Spotify"))
    }
}
