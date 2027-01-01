/*
 * Copyright 2025
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.ietf.ietfsched.ui;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import androidx.fragment.app.Fragment;
import org.ietf.ietfsched.R;
import org.ietf.ietfsched.util.GeckoViewHelper;
import org.ietf.ietfsched.util.JoinDiag;
import org.mozilla.geckoview.GeckoView;

/**
 * Manages the Join tab GeckoView for SessionDetailFragment.
 * Displays Meetecho Lite URL for on-site meeting participation.
 */
public class SessionJoinTabManager extends BaseGeckoViewTabManager {
    private static final String TAG = "SessionJoinTabManager";
    private static final String TAB_JOIN = "join";
    private static final long HEARTBEAT_MS = 15000L;
    private boolean mAppForeground = true;
    private Boolean mLastKeepAliveActive;
    private String mLastTitleString;
    private String mLastOnsiteUrl;
    private final Handler mDiagHandler = new Handler(Looper.getMainLooper());
    private boolean mHeartbeatRunning;
    private final Runnable mHeartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            logHeartbeat("tick");
            if (mHeartbeatRunning) {
                mDiagHandler.postDelayed(this, HEARTBEAT_MS);
            }
        }
    };

    public SessionJoinTabManager(Fragment fragment, ViewGroup rootView, android.widget.TabHost tabHost,
            java.util.Map<String, GeckoViewHelper> geckoViewHelpers,
            java.util.Map<String, String> geckoViewTabUrls,
            java.util.Map<String, String> geckoViewInitialUrls) {
        super(fragment, rootView, tabHost, geckoViewHelpers, geckoViewTabUrls, geckoViewInitialUrls,
                TAB_JOIN, true); // Join tab is deep - navigation stays within GeckoView
        // Meetecho Datatracker login uses window.open + window.opener token handoff.
        // Do not reload Meetecho after OAuth ? that wipes the in-memory handoff.
        mGeckoViewHelper.setOAuthPopupsEnabled(true);
        mGeckoViewHelper.setJoinDiagnostics(true);
        mGeckoViewHelper.setPageLoadCallback(new GeckoViewHelper.PageLoadCallback() {
            @Override
            public void onPageLoadComplete(String uri) {
                JoinDiag.i("page load complete " + uri + " " + mGeckoViewHelper.diagnosticState());
                applyKeepAlive();
            }
        });
        mGeckoViewHelper.setSessionDiedCallback(new GeckoViewHelper.SessionDiedCallback() {
            @Override
            public void onSessionDied(boolean popup) {
                recoverDeadSession(popup ? "popup died" : "main session died");
            }
        });
        JoinDiag.i("Join manager created");
    }

    /**
     * Join uses dedicated lab-style TextureView siblings in {@code tab_session_join}, not the
     * shared Notes SurfaceView.
     */
    public void initializeGeckoView(GeckoView unusedSharedGeckoView) {
        initializeDedicatedJoinGeckoViews();
    }

    public void initializeDedicatedJoinGeckoViews() {
        if (mRootView == null) {
            Log.w(TAG, "initializeDedicatedJoinGeckoViews: mRootView is null");
            return;
        }
        GeckoView main = mRootView.findViewById(R.id.join_gecko_main);
        GeckoView popup = mRootView.findViewById(R.id.join_gecko_oauth_popup);
        if (main == null || popup == null) {
            Log.e(TAG, "initializeDedicatedJoinGeckoViews: join_gecko_main/popup missing from layout");
            return;
        }
        // TextureView siblings, fixed in layout — never reparented.
        main.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        popup.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        mGeckoViewHelper.setOAuthPopupGeckoView(popup);
        mGeckoViewHelper.initialize(main);
        Log.d(TAG, "initializeDedicatedJoinGeckoViews: main+popup TextureView ready");
    }

    public void updateJoinTab(String titleString, GeckoView sharedGeckoView) {
        updateJoinTab(titleString, sharedGeckoView, null);
    }

    public void updateJoinTab(String titleString, GeckoView sharedGeckoView, String onsiteUrl) {
        Log.d(TAG, "updateJoinTab: titleString=" + titleString + ", onsiteUrl=" + onsiteUrl
                + ", mRootView=" + (mRootView != null));
        if (titleString == null && (onsiteUrl == null || onsiteUrl.isEmpty())) {
            Log.w(TAG, "updateJoinTab: titleString is null, showing loading message");
            initializeDedicatedJoinGeckoViews();
            loadLoadingMessage(null, R.id.tab_session_join,
                    "Join information is being downloaded. Please check back in a moment or use the Refresh button.");
            return;
        }

        if (mRootView == null) {
            Log.w(TAG, "updateJoinTab: mRootView is null, returning");
            return;
        }

        boolean joinTabActive = mTabHost != null && TAB_JOIN.equals(mTabHost.getCurrentTabTag());
        mLastTitleString = titleString;
        mLastOnsiteUrl = onsiteUrl;
        final String meetechoUrl = resolveJoinUrl(titleString, onsiteUrl);
        Log.d(TAG, "updateJoinTab: Join URL='" + meetechoUrl + "' from title='" + titleString + "'");

        if (meetechoUrl != null && !meetechoUrl.isEmpty()) {

            String lastUrl = mGeckoViewTabUrls.get(TAB_JOIN);
            if (!meetechoUrl.equals(lastUrl)) {
                Log.d(TAG, "updateJoinTab: URL changed, joinTabActive=" + joinTabActive);
                mGeckoViewTabUrls.put(TAB_JOIN, meetechoUrl);
                if (mGeckoViewInitialUrls.get(TAB_JOIN) == null) {
                    mGeckoViewInitialUrls.put(TAB_JOIN, meetechoUrl);
                }
            } else {
                Log.d(TAG, "updateJoinTab: URL unchanged: " + meetechoUrl);
            }

            if (!joinTabActive) {
                Log.d(TAG, "updateJoinTab: Skipping init/load - Join tab not active");
                JoinDiag.i("updateJoinTab skipped load because Join tab is hidden; keepAlive still applied "
                        + mGeckoViewHelper.diagnosticState());
                applyKeepAlive();
                return;
            }

            initializeDedicatedJoinGeckoViews();

            if (mGeckoViewHelper.getGeckoView() == null || mGeckoViewHelper.getGeckoSession() == null) {
                Log.w(TAG, "updateJoinTab: GeckoView not initialized");
                return;
            }

            if (mGeckoViewHelper.isOAuthPopupOpen()) {
                Log.d(TAG, "updateJoinTab: OAuth in progress, preserving popup");
                JoinDiag.i("updateJoinTab preserving OAuth popup " + mGeckoViewHelper.diagnosticState());
                return;
            }

            if (!meetechoUrl.equals(lastUrl)) {
                Log.d(TAG, "updateJoinTab: Loading URL: " + meetechoUrl);
                JoinDiag.i("updateJoinTab loading changed URL " + meetechoUrl);
                mGeckoViewHelper.loadUrl(meetechoUrl);
            } else if (!mGeckoViewHelper.hasMainSessionContent()) {
                Log.d(TAG, "updateJoinTab: Loading initial URL: " + meetechoUrl);
                JoinDiag.i("updateJoinTab loading initial URL " + meetechoUrl);
                mGeckoViewHelper.loadUrl(meetechoUrl);
            } else {
                Log.d(TAG, "updateJoinTab: Preserving loaded session at " + mGeckoViewHelper.getCurrentUrl());
                JoinDiag.i("updateJoinTab preserving loaded session " + mGeckoViewHelper.diagnosticState());
            }
            applyKeepAlive();
        } else {
            Log.w(TAG, "updateJoinTab: no Join URL for this session");
            mGeckoViewTabUrls.remove(TAB_JOIN);
            mGeckoViewInitialUrls.remove(TAB_JOIN);
            if (joinTabActive) {
                initializeDedicatedJoinGeckoViews();
                loadLoadingMessage(null, R.id.tab_session_join,
                        "Join information is being downloaded. Please check back in a moment or use the Refresh button.");
            }
        }
    }

    public void updateJoinTab(String titleString) {
        updateJoinTab(titleString, null, null);
    }

    /**
     * Record whether the session screen is in the foreground. Join keep-alive
     * stays on across lock/unlock; it stops only when the session is left.
     */
    public void setAppForeground(boolean foreground) {
        if (mAppForeground != foreground) {
            JoinDiag.i("appForeground " + foreground
                    + " tab=" + currentTab()
                    + " " + mGeckoViewHelper.diagnosticState());
        }
        mAppForeground = foreground;
        applyKeepAlive();
        if (foreground) {
            recoverDeadSession("resume");
        }
        logHeartbeat(foreground ? "foreground" : "background");
    }

    public void stopDiagnostics() {
        mHeartbeatRunning = false;
        mDiagHandler.removeCallbacks(mHeartbeatRunnable);
        mGeckoViewHelper.setActive(false);
        JoinDiag.i("diagnostics stopped " + mGeckoViewHelper.diagnosticState());
    }

    /**
     * If Gecko closed the Join session while the meeting screen was locked or
     * backgrounded, reopen the original entry URL. Never reload during OAuth.
     */
    public void recoverDeadSession(String reason) {
        if (mGeckoViewHelper.isOAuthPopupOpen()) {
            JoinDiag.i("recover skipped, OAuth in progress reason=" + reason
                    + " " + mGeckoViewHelper.diagnosticState());
            return;
        }
        boolean hadContent = mGeckoViewHelper.hasMainSessionContent();
        boolean alive = mGeckoViewHelper.isMainSessionOpen();
        if (!hadContent || alive) {
            return;
        }
        JoinDiag.w("recovering dead Join session reason=" + reason
                + " " + mGeckoViewHelper.diagnosticState());
        reloadJoinEntryUrl(mLastTitleString, mLastOnsiteUrl);
    }

    /**
     * Reload the original Meetecho entry URL. Refuses while Datatracker OAuth is open.
     *
     * @return true if a reload was started
     */
    public boolean reloadJoinEntryUrl(String titleString, String onsiteUrl) {
        if (mGeckoViewHelper.isOAuthPopupOpen()) {
            Log.d(TAG, "reloadJoinEntryUrl: OAuth in progress, skipping reload");
            JoinDiag.i("manual reload skipped: OAuth in progress "
                    + mGeckoViewHelper.diagnosticState());
            return false;
        }
        final String meetechoUrl = resolveJoinUrl(titleString, onsiteUrl);
        if (meetechoUrl == null || meetechoUrl.isEmpty()) {
            Log.w(TAG, "reloadJoinEntryUrl: no Join URL");
            JoinDiag.w("manual reload failed: no Join URL");
            return false;
        }
        initializeDedicatedJoinGeckoViews();
        if (mGeckoViewHelper.getGeckoView() == null || mGeckoViewHelper.getGeckoSession() == null
                || !mGeckoViewHelper.isMainSessionOpen()) {
            JoinDiag.i("reload reopening closed Join session");
            mGeckoViewHelper.reinitialize();
        }
        if (mGeckoViewHelper.getGeckoView() == null || !mGeckoViewHelper.isMainSessionOpen()) {
            Log.w(TAG, "reloadJoinEntryUrl: GeckoView not initialized");
            JoinDiag.w("manual reload failed: GeckoView not initialized");
            return false;
        }
        Log.d(TAG, "reloadJoinEntryUrl: loading " + meetechoUrl);
        JoinDiag.i("manual reload loading " + meetechoUrl
                + " previous=" + mGeckoViewHelper.diagnosticState());
        mGeckoViewTabUrls.put(TAB_JOIN, meetechoUrl);
        if (mGeckoViewInitialUrls.get(TAB_JOIN) == null) {
            mGeckoViewInitialUrls.put(TAB_JOIN, meetechoUrl);
        }
        mGeckoViewHelper.loadUrl(meetechoUrl);
        applyKeepAlive();
        return true;
    }

    private void applyKeepAlive() {
        boolean loaded = mGeckoViewHelper.hasOpenSession()
                && mGeckoViewHelper.isMainSessionOpen()
                && (mGeckoViewHelper.hasMainSessionContent() || mGeckoViewHelper.isOAuthPopupOpen());
        // Keep Join alive across lock/unlock. Foreground is logged, not used as the off switch.
        boolean active = loaded;
        if (mLastKeepAliveActive == null || mLastKeepAliveActive.booleanValue() != active) {
            JoinDiag.i("keepAlive fg=" + mAppForeground
                    + " loaded=" + loaded
                    + " tab=" + currentTab()
                    + " -> active=" + active
                    + " " + mGeckoViewHelper.diagnosticState());
            mLastKeepAliveActive = active;
        }
        mGeckoViewHelper.setActive(active);
        if (mGeckoViewHelper.hasOpenSession()) {
            startHeartbeat();
        }
    }

    private void startHeartbeat() {
        if (mHeartbeatRunning) {
            return;
        }
        mHeartbeatRunning = true;
        mDiagHandler.removeCallbacks(mHeartbeatRunnable);
        mDiagHandler.postDelayed(mHeartbeatRunnable, HEARTBEAT_MS);
        logHeartbeat("start");
    }

    private void logHeartbeat(String reason) {
        String tab = currentTab();
        JoinDiag.i("heartbeat reason=" + reason
                + " fg=" + mAppForeground
                + " tab=" + tab
                + " joinTab=" + TAB_JOIN.equals(tab)
                + " " + mGeckoViewHelper.diagnosticState());
    }

    private String currentTab() {
        return mTabHost != null ? mTabHost.getCurrentTabTag() : null;
    }

    /**
     * Prefer the official onsite URL ({@code ?session=}). Fall back to the
     * acronym URL when the stored link is missing.
     */
    private String resolveJoinUrl(String titleString, String onsiteUrl) {
        if (onsiteUrl != null) {
            String trimmed = onsiteUrl.trim();
            if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                return trimmed;
            }
        }
        String groupAcronym = extractGroupAcronym(titleString);
        if (groupAcronym == null || groupAcronym.isEmpty()) {
            return null;
        }
        int meetingNumber = org.ietf.ietfsched.util.MeetingPreferences.getCurrentMeetingNumber(
                mFragment.getActivity());
        return "https://meetings.conf.meetecho.com/onsite" + meetingNumber + "/?group=" + groupAcronym;
    }

    private String extractGroupAcronym(String titleString) {
        if (titleString == null || !titleString.contains(" - ")) {
            return null;
        }

        String[] parts = titleString.split(" - ", 3);
        Log.d(TAG, "updateJoinTab: Split title into " + parts.length + " parts");

        if (parts.length >= 2) {
            String groupAcronym = parts[1].toLowerCase(java.util.Locale.ROOT).trim();
            if (groupAcronym.startsWith("-")) {
                groupAcronym = groupAcronym.substring(1).trim();
            }
            return groupAcronym;
        } else if (parts.length == 1 && titleString.startsWith(" -")) {
            String[] altParts = titleString.split(" -", 3);
            if (altParts.length >= 2) {
                return altParts[1].split(" -", 2)[0].toLowerCase(java.util.Locale.ROOT).trim();
            }
        }
        return null;
    }

    @Override
    protected String getErrorMessage() {
        return mFragment.getString(R.string.join_error_message);
    }
}
