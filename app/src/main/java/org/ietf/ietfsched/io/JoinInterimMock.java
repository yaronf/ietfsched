/*
 * Copyright 2027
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

package org.ietf.ietfsched.io;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import org.ietf.ietfsched.provider.ScheduleContract.Blocks;
import org.ietf.ietfsched.provider.ScheduleContract.Rooms;
import org.ietf.ietfsched.provider.ScheduleContract.Sessions;
import org.ietf.ietfsched.util.ParserUtils;

import java.time.Instant;

/**
 * Branch-only mock so Join can open the 5 Jan 2027 SCHC interim.
 * Remove before merging a production #51 fix.
 */
public final class JoinInterimMock {
    private static final String TAG = "JoinInterimMock";

    /** Set false to disable the mock without deleting this class. */
    public static final boolean ENABLED = true;

    public static final String SESSION_KEY = "mock-schc-interim-36180";
    public static final String SESSION_ID = Sessions.generateSessionId(SESSION_KEY);
    public static final String SESSION_TITLE = "INT - schc - SCHC interim mock";
    public static final String JOIN_URL =
            "https://meetings.conf.meetecho.com/interim/?session=36180";
    public static final String AGENDA_URL =
            "https://datatracker.ietf.org/meeting/interim-2027-schc-01/session/schc";

    private static final String ROOM_NAME = "Online";
    private static final String BLOCK_TITLE = "SCHC interim mock";
    private static final long START_MILLIS = Instant.parse("2027-01-05T14:00:00Z").toEpochMilli();
    private static final long END_MILLIS = Instant.parse("2027-01-05T15:00:00Z").toEpochMilli();

    private JoinInterimMock() {}

    public static void ensureInstalled(Context context) {
        if (!ENABLED || context == null) {
            return;
        }
        ensureInstalled(context.getContentResolver());
    }

    public static void ensureInstalled(ContentResolver resolver) {
        if (!ENABLED || resolver == null) {
            return;
        }
        try {
            final String roomId = Rooms.generateRoomId(ROOM_NAME);
            final String blockId = Blocks.generateBlockId(START_MILLIS, END_MILLIS) + "mockschc";
            final long updated = System.currentTimeMillis();

            if (!rowExists(resolver, Rooms.buildRoomUri(roomId), Rooms.ROOM_ID)) {
                ContentValues room = new ContentValues();
                room.put(Rooms.ROOM_ID, roomId);
                room.put(Rooms.ROOM_NAME, ROOM_NAME);
                room.put(Rooms.ROOM_FLOOR, " ");
                resolver.insert(Rooms.CONTENT_URI, room);
            }

            ContentValues block = new ContentValues();
            block.put(Blocks.UPDATED, updated);
            block.put(Blocks.BLOCK_ID, blockId);
            block.put(Blocks.BLOCK_TITLE, BLOCK_TITLE);
            block.put(Blocks.BLOCK_START, START_MILLIS);
            block.put(Blocks.BLOCK_END, END_MILLIS);
            block.put(Blocks.BLOCK_TYPE, ParserUtils.BLOCK_TYPE_SESSION);
            if (rowExists(resolver, Blocks.buildBlockUri(blockId), Blocks.BLOCK_ID)) {
                resolver.update(Blocks.buildBlockUri(blockId), block, null, null);
            } else {
                resolver.insert(Blocks.CONTENT_URI, block);
            }

            ContentValues session = new ContentValues();
            session.put(Sessions.UPDATED, updated);
            session.put(Sessions.SESSION_ID, SESSION_ID);
            session.put(Sessions.SESSION_TITLE, SESSION_TITLE);
            session.put(Sessions.SESSION_ABSTRACT,
                    "Mock session for issue 51. Join opens the 5 Jan 2027 SCHC interim Meetecho room.");
            session.put(Sessions.SESSION_URL, AGENDA_URL);
            session.put(Sessions.SESSION_MODERATOR_URL, JOIN_URL);
            session.put(Sessions.BLOCK_ID, blockId);
            session.put(Sessions.ROOM_ID, roomId);
            session.put(Sessions.SESSION_IS_BOF, 0);
            Uri sessionUri = Sessions.buildSessionUri(SESSION_ID);
            if (rowExists(resolver, sessionUri, Sessions.SESSION_ID)) {
                resolver.update(sessionUri, session, null, null);
            } else {
                resolver.insert(Sessions.CONTENT_URI, session);
            }
            Log.i(TAG, "Installed mock SCHC interim session " + SESSION_ID);
        } catch (Exception e) {
            Log.w(TAG, "Failed to install mock SCHC interim session", e);
        }
    }

    private static boolean rowExists(ContentResolver resolver, Uri uri, String column) {
        Cursor cursor = null;
        try {
            cursor = resolver.query(uri, new String[] { column }, null, null, null);
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }
}
