import type { PluginUiMethods } from "./ui.js";
/** Version-one JSON transport types. See README for the implemented capability subset. */
export type AudioQualityTier = "standard" | "high" | "lossless" | "hiResolution" | "immersive" | "master";
export type Availability = "unknown" | "playable" | "previewOnly" | "loginRequired" |
  "subscriptionRequired" | "regionRestricted" | "copyrightRestricted" | "unavailable";

/** `id` is opaque within the declaring plugin; duration is in milliseconds. */
export interface MusicTrack {
  id: string;
  /** Present when a resolver plugin receives a track from another source. */
  source?: string;
  title: string;
  artists: Array<{ id?: string; name: string }>;
  album?: { id?: string; name: string; artworkUrl?: string };
  /** Source-local identifier for the track within its album. */
  albumTrackId?: string;
  /** Twelve-character ISO recording code, without separators. */
  isrc?: string;
  artworkUrl?: string;
  durationMs?: number;
  availability?: Availability;
  bestQuality?: AudioQualityTier;
  /** Bits per second. */
  bestBitrate?: number;
}

export interface MusicPage<T> {
  items: T[];
  /** One-based page number. */
  page: number;
  pageSize: number;
  total?: number;
  hasMore: boolean;
}

export type PlaybackResolution =
  | { type: "playable"; url: string; headers?: Record<string, string>; actualQuality?: AudioQualityTier;
      bitrate?: number; format?: string; expiresAtEpochMs?: number; credential?: "active" }
  | { type: "localTrack"; id: string }
  | { type: "preview"; url: string; durationMs?: number }
  | { type: "loginRequired" | "subscriptionRequired" | "regionRestricted" | "copyrightRestricted" }
  | { type: "unavailable"; reason?: string };

export interface LyricSyllable { text: string; startTimeMs: number; endTimeMs: number }

export interface LyricLine {
  /** Absolute milliseconds from start of track. */
  timeMs: number;
  durationMs?: number;
  text: string;
  translation?: string;
  romanization?: string;
  syllables?: LyricSyllable[];
}
export interface LyricsResult { lines: LyricLine[]; isUnsynchronized?: boolean }

export type HttpBinding =
  | { name: string; op: "concat"; parts: string[] }
  | { name: string; op: "md5_hex" | "md5_hex_upper" | "sha1_hex" | "sha256_hex" | "url_encode" | "json_escape"; input: string }
  | { name: string; op: "djb2_hash33"; input: string; seed?: number }
  | { name: string; op: "aes_128_ecb_hex_upper"; input: string; key: string };

export interface HttpResponse { status: number; headers: Record<string, string>; body: string }
export interface HostContext {
  readonly apiVersion: 1;
  readonly platform: "android" | "windows" | "web";
  /** Opaque host account identity. No raw credentials are exposed. */
  readonly account: (AccountSummary & { accountId?: string }) | null;
  http: { request(request: { url: string; method?: "GET" | "POST" | "PUT" | "DELETE"; headers?: Record<string, string>; body?: string; maxResponseBytes?: number; responseEncoding?: "utf8" | "base64"; credential?: "active"; jar?: "login"; bindings?: HttpBinding[] }): Promise<HttpResponse> };
  /** Anonymous, permission-checked progressive media metadata during resolvePlayback. */
  localMedia?: {
    search(query: string, page: number, pageSize: number): Promise<MusicPage<MusicTrack>>;
    lyrics(id: string): Promise<LyricsResult>;
    isFavorite(id: string): Promise<boolean>;
    setFavorite(id: string, favorite: boolean): Promise<null>;
    /** Execute the current playlist request against the host index using its original arguments. */
    playlist(): Promise<MusicPage<PlaylistSummary> | PlaylistSummary | PlaylistDetail | null>;
    albums?(): Promise<MusicPage<AlbumSummary> | CollectionDetail<AlbumSummary>>;
    artists?(): Promise<MusicPage<ArtistSummary> | CollectionDetail<ArtistSummary>>;
    scan?(): Promise<{ total: number; added: number; updated: number; removed: number }>;
    recognize?(id: string): Promise<{ matched: boolean; title?: string; artists?: string; album?: string }>;
  };
  auth?: {
    commitSession(spec: { displayName: string; accountId?: string; fields?: Record<string, string>; jarFields?: Record<string, string> }): Promise<null>;
    signOut(): Promise<null>;
    clearJar(): Promise<null>;
  };
  media?: { durationMs(url: string): Promise<number | null> };
  lan?: { origin(): Promise<string | null>; signedIn(): Promise<boolean>; sha256(value: string): Promise<string>; signIn(token: string): Promise<null>; signOut(): Promise<null> };
  storage: { get(key: string): Promise<string | null>; set(key: string, value: string): Promise<void>; remove(key: string): Promise<void> };
  log: { info(message: string): void; warn(message: string): void; error(message: string): void };
}

export interface AccountSummary { id: string; displayName: string; avatarUrl?: string; subtitle?: string }
export type AuthenticationState =
  | { type: "notRequired" }
  | { type: "signedOut" }
  | { type: "signedIn"; account: AccountSummary }
  | { type: "expired"; accountId?: string };

export type PluginErrorCode = "UNSUPPORTED_OPERATION" | "INVALID_ARGUMENT" | "LOGIN_REQUIRED" | "AUTH_EXPIRED" |
  "PERMISSION_DENIED" | "RATE_LIMITED" | "NETWORK_REQUEST_FAILED" | "NOT_FOUND" | "PLUGIN_ERROR";
export class PluginError extends Error {
  constructor(readonly code: PluginErrorCode, message = code) { super(message); this.name = "PluginError"; }
}

export interface PlaylistSummary { id: string; title: string; artworkUrl?: string; creatorName?: string; description?: string; trackCount?: number; playCount?: number; isEditable?: boolean }
export interface AlbumSummary { id: string; title: string; artists?: Array<{ id?: string; name: string }>; artworkUrl?: string; trackCount?: number; releaseDate?: string }
export interface ArtistSummary { id: string; name: string; artworkUrl?: string; description?: string; songCount?: number; albumCount?: number }
export interface RankingSummary { id: string; title: string; subtitle?: string; artworkUrl?: string }
export interface CollectionDetail<T> { summary: T; tracks: MusicPage<MusicTrack> }
export interface PlaylistDetail extends CollectionDetail<PlaylistSummary> { memberIds?: string[] }
export interface HomeFeed { recommendedPlaylists: PlaylistSummary[]; newSongs: MusicTrack[]; rankings: RankingSummary[] }

export interface MusicPlugin extends PluginUiMethods {
  search?(query: string, page: number, pageSize: number, context: HostContext): Promise<MusicPage<MusicTrack>>;
  resolvePlayback?(track: MusicTrack, quality: AudioQualityTier, context: HostContext): Promise<PlaybackResolution>;
  resolveDownload?(track: MusicTrack, quality: AudioQualityTier, context: HostContext): Promise<PlaybackResolution>;
  /** Resolve a track owned by another source. Requires the `resolver` capability. */
  resolveFallback?(track: MusicTrack, quality: AudioQualityTier, context: HostContext): Promise<PlaybackResolution>;
  lyrics?(track: MusicTrack, context: HostContext): Promise<LyricsResult>;
  playlists?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<PlaylistSummary>>;
  /** List only playlists the selected account can append tracks to. */
  writablePlaylists?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<PlaylistSummary>>;
  createPlaylist?(name: string, context: HostContext): Promise<PlaylistSummary>;
  movePlaylistMember?(playlistId: string, memberId: string, anchorId: string, before: boolean, context: HostContext): Promise<void>;
  removePlaylistMember?(playlistId: string, memberId: string, context: HostContext): Promise<void>;
  deletePlaylist?(playlistId: string, context: HostContext): Promise<void>;
  renamePlaylist?(playlistId: string, name: string, context: HostContext): Promise<void>;
  addTrackToPlaylist?(track: MusicTrack, playlistId: string, context: HostContext): Promise<void>;
  searchPlaylists?(query: string, page: number, pageSize: number, context: HostContext): Promise<MusicPage<PlaylistSummary>>;
  playlistDetail?(id: string, page: number, pageSize: number, context: HostContext): Promise<PlaylistDetail>;
  searchAlbums?(query: string, page: number, pageSize: number, context: HostContext): Promise<MusicPage<AlbumSummary>>;
  albumDetail?(id: string, page: number, pageSize: number, context: HostContext): Promise<CollectionDetail<AlbumSummary>>;
  searchArtists?(query: string, page: number, pageSize: number, context: HostContext): Promise<MusicPage<ArtistSummary>>;
  artistDetail?(id: string, page: number, pageSize: number, context: HostContext): Promise<CollectionDetail<ArtistSummary>>;
  rankings?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<RankingSummary>>;
  rankingTracks?(id: string, page: number, pageSize: number, context: HostContext): Promise<MusicPage<MusicTrack>>;
  homeFeed?(playlistLimit: number, newSongLimit: number, rankingLimit: number, context: HostContext): Promise<HomeFeed>;
  accountSummary?(context: HostContext): Promise<AccountSummary | null>;
  userPlaylists?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<PlaylistSummary>>;
  savedAlbums?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<AlbumSummary>>;
  followedArtists?(page: number, pageSize: number, context: HostContext): Promise<MusicPage<ArtistSummary>>;
  isFavorite?(track: MusicTrack, context: HostContext): Promise<boolean>;
  setFavorite?(track: MusicTrack, favorite: boolean, context: HostContext): Promise<void>;
  /** Requires authentication capability and a matching Manifest authentication policy. */
  authenticationStatus?(context: HostContext): Promise<AuthenticationState>;
}

export function definePlugin<T extends MusicPlugin>(plugin: T): T { return plugin; }
