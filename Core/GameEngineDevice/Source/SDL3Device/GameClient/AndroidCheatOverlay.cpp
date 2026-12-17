/*
**      Command & Conquer Generals Zero Hour(tm)
**      Copyright 2025 Electronic Arts Inc.
**
**      This program is free software: you can redistribute it and/or modify
**      it under the terms of the GNU General Public License as published by
**      the Free Software Foundation, either version 3 of the License, or
**      (at your option) any later version.
*/

#include "SDL3Device/GameClient/AndroidCheatOverlay.h"

#if defined(__ANDROID__)

#include <SDL3/SDL_system.h>
#include <jni.h>
#include <atomic>

namespace
{
        // Mohammad Alwadi 17/12/2026 The launcher's diplomacy choice (DiplomacySettings.java), handed
        // over by GeneralsZHActivity before the game runs: 0 off, 1 live, 2 free; and "last side
        // standing". Applied at the start of every Zero Hour skirmish match (applyMatchSettings).
        std::atomic<int> s_diplomacyMode(0);
        std::atomic<bool> s_lastSideStanding(false);
}

#if defined(_ALLOW_DEBUG_CHEATS_IN_RELEASE)

#include "Common/MessageStream.h"
#include "GameClient/InGameUI.h"
#include "GameLogic/GameLogic.h"
#if defined(RTS_ZEROHOUR)
#include "Common/Player.h"
#include "Common/PlayerList.h"
#include "GameClient/Drawable.h"
#include "GameClient/InGameUI.h"
#include "GameLogic/GXSinglePlayerCheat.h"
#include "GameLogic/Object.h"
#else
#include "GameLogic/GXSinglePlayerCheat.h"
#endif

#include <mutex>
#include <deque>
#include <vector>
#include <cstdio>

namespace
{
        std::mutex s_commandMutex;
        std::deque<int> s_pendingCommands;

        bool s_visibilityKnown = false;
        bool s_lastVisible = false;

        bool callActivity(const char* name, const char* signature, const jvalue* args)
        {
                JNIEnv* jni = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
                jobject activity = static_cast<jobject>(SDL_GetAndroidActivity());

                if (jni == nullptr || activity == nullptr)
                        return false;

                jclass activityClass = jni->GetObjectClass(activity);
                jmethodID method = jni->GetMethodID(activityClass, name, signature);
                bool called = false;

                if (method != nullptr)
                {
                        jni->CallVoidMethodA(activity, method, args);
                        called = true;
                }

                if (jni->ExceptionCheck())
                {
                        jni->ExceptionClear();
                        called = false;
                }

                jni->DeleteLocalRef(activityClass);
                jni->DeleteLocalRef(activity);
                return called;
        }

        // GeneralsX @feature Android port 17/12/2026 The see-through "deselect" button on the right of
        // the screen (GeneralsZHActivity): shown during a match, either game, multiplayer included --
        // it is not a cheat, only what tapping empty ground does. DESELECT_COMMAND clears the
        // selection the same way the game does (InGameUI::deselectAllDrawables posts it to the logic).
        const int DESELECT_COMMAND = 107;
        bool s_deselectKnown = false;
        bool s_deselectVisible = false;

        void updateDeselectVisibility()
        {
                const bool visible = TheGameLogic != nullptr && TheGameLogic->isInGame()
                        && !TheGameLogic->isInShellGame() && !TheGameLogic->isInReplayGame();
                if (s_deselectKnown && visible == s_deselectVisible)
                        return;
                jvalue args[1];
                args[0].z = visible ? JNI_TRUE : JNI_FALSE;
                if (callActivity("setDeselectButtonVisible", "(Z)V", args))
                {
                        s_deselectKnown = true;
                        s_deselectVisible = visible;
                }
        }

        void deselectAll()
        {
                if (TheInGameUI != nullptr && TheGameLogic != nullptr && TheGameLogic->isInGame()
                        && !TheGameLogic->isInShellGame())
                        TheInGameUI->deselectAllDrawables();
        }

        void updateVisibility()
        {
                // Keep the overlay available in Shell and non-multiplayer modes.
                // Multiplayer commands remain blocked independently in executeCommand().
                const bool visible = TheGameLogic == nullptr ||
                        !TheGameLogic->isInMultiplayerGame();

                if (s_visibilityKnown && visible == s_lastVisible)
                        return;

                jvalue args[1];
                args[0].z = visible ? JNI_TRUE : JNI_FALSE;

                if (callActivity("setCheatOverlayVisible", "(Z)V", args))
                {
                        s_visibilityKnown = true;
                        s_lastVisible = visible;
                }
        }
#if defined(RTS_ZEROHOUR)
        // GeneralsX @feature Android port 09/12/2026 Commands 10 and 11 go through the logic-side
        // cheat message (GXSinglePlayerCheat.h), so a replay repeats them: instant build for every
        // side, and switching the owner of the selected unit between enemy and ally.
        void showMessage(const WideChar *text)
        {
                if (TheInGameUI != nullptr)
                        TheInGameUI->messageNoFormat(UnicodeString(text));
        }

        // Command numbers the Java overlay sends (CheatOverlayView): 0-9 the classic cheats, 10
        // instant build for everyone, PLAYERS_REQUEST for the diplomacy matrix, and
        // DIPLOMACY_BASE + (a * MAX_PLAYER_COUNT + b) * 2 + (ally ? 1 : 0) to set sides a and b.
        const int INSTANT_BUILD_ALL_COMMAND = 10;
        const int PLAYERS_REQUEST = 100;
        const int LAST_MAN_STANDING_OFF = 101;
        const int LAST_MAN_STANDING_ON = 102;
        const int OFFER_ACCEPT = 103;
        const int OFFER_REJECT = 104;
        const int LIVE_DIPLOMACY_OFF = 105;
        const int LIVE_DIPLOMACY_ON = 106;
        const int REQUEST_ACCEPT = 108;
        const int REQUEST_REJECT = 109;
        // Live diplomacy: GIFT_BASE + index * 2 + (big ? 1 : 0) gives 1,000 or 5,000;
        // BRIBE_BASE + ally * MAX_PLAYER_COUNT + target pays ally to declare war on target.
        const int GIFT_BASE = 1000;
        const int GIFT_END = GIFT_BASE + MAX_PLAYER_COUNT * 2;
        const int BRIBE_BASE = 1100;
        const int BRIBE_END = BRIBE_BASE + MAX_PLAYER_COUNT * MAX_PLAYER_COUNT;
        const int DIPLOMACY_BASE = 200;
        const int DIPLOMACY_END = DIPLOMACY_BASE + MAX_PLAYER_COUNT * MAX_PLAYER_COUNT * 2;

        void sendInstantBuildAll()
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;

                const Bool turningOn = !GXSinglePlayerCheat::allSidesBuildInstantly();
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::INSTANT_BUILD_ALL);
                showMessage(turningOn ? L"Instant Build for all players is ON"
                                      : L"Instant Build for all players is OFF");
        }

        void appendAscii(std::vector<jchar> &out, const char *text)
        {
                while (*text != '\0')
                        out.push_back((jchar)(unsigned char)*text++);
        }

        // WideChar is UTF-32 on Android; Java strings are UTF-16.
        void appendWide(std::vector<jchar> &out, const WideChar *text)
        {
                for (; text != nullptr && *text != 0; ++text)
                {
                        unsigned int cp = (unsigned int)*text;
                        if (cp == '\t' || cp == '\n')
                                cp = ' ';
                        if (cp > 0xFFFF && cp <= 0x10FFFF)
                        {
                                cp -= 0x10000;
                                out.push_back((jchar)(0xD800 + (cp >> 10)));
                                out.push_back((jchar)(0xDC00 + (cp & 0x3FF)));
                        }
                        else if (cp <= 0xFFFF)
                        {
                                out.push_back((jchar)cp);
                        }
                }
        }

        /// Send the diplomacy matrix to the overlay, one record per line:
        ///   "P<TAB>index<TAB>colour (ARGB hex)<TAB>1 if local else 0<TAB>name" for each side, then
        ///   "R<TAB>a<TAB>b<TAB>relationship of a towards b (0 enemy, 1 neutral, 2 ally)<TAB>1 if betrayed" for each pair,
        ///   "L<TAB>1 or 0" for the last-side-standing rule.
        void pushPlayers()
        {
                std::vector<jchar> payload;
                Player *local = ThePlayerList != nullptr ? ThePlayerList->getLocalPlayer() : nullptr;
                if (GXSinglePlayerCheat::menuAvailable() && local != nullptr)
                {
                        std::vector<Player *> sides;
                        for (Int i = 0; i < ThePlayerList->getPlayerCount(); ++i)
                        {
                                Player *player = ThePlayerList->getNthPlayer(i);
                                if (GXSinglePlayerCheat::isDiplomacySide(player))
                                        sides.push_back(player);
                        }
                        char line[96];
                        for (size_t i = 0; i < sides.size(); ++i)
                        {
                                snprintf(line, sizeof(line), "P\t%d\t%08X\t%d\t", (int)sides[i]->getPlayerIndex(),
                                        (unsigned int)sides[i]->getPlayerColor(), sides[i] == local ? 1 : 0);
                                appendAscii(payload, line);
                                appendWide(payload, sides[i]->getPlayerDisplayName().str());
                                appendAscii(payload, "\n");
                        }
                        for (size_t a = 0; a < sides.size(); ++a)
                        {
                                for (size_t b = 0; b < sides.size(); ++b)
                                {
                                        if (a == b)
                                                continue;
                                        snprintf(line, sizeof(line), "R\t%d\t%d\t%d\t%d\n", (int)sides[a]->getPlayerIndex(),
                                                (int)sides[b]->getPlayerIndex(),
                                                (int)sides[a]->getRelationship(sides[b]->getDefaultTeam()),
                                                GXSinglePlayerCheat::isBetrayed(sides[a]->getPlayerIndex(), sides[b]->getPlayerIndex()) ? 1 : 0);
                                        appendAscii(payload, line);
                                }
                        }
                        // "O<TAB>index<TAB>opinion": each computer player's opinion of the local player,
                        // the relationship meter, sent while live diplomacy is on.
                        if (GXSinglePlayerCheat::diplomacyState().liveDiplomacy)
                        {
                                for (size_t i = 0; i < sides.size(); ++i)
                                {
                                        if (sides[i] == local || sides[i]->getPlayerType() != PLAYER_COMPUTER)
                                                continue;
                                        snprintf(line, sizeof(line), "O\t%d\t%d\n", (int)sides[i]->getPlayerIndex(),
                                                (int)GXSinglePlayerCheat::opinionOf(sides[i], local));
                                        appendAscii(payload, line);
                                }
                        }
                        snprintf(line, sizeof(line), "L\t%d\nD\t%d\n",
                                GXSinglePlayerCheat::diplomacyState().lastManStanding ? 1 : 0,
                                GXSinglePlayerCheat::diplomacyState().liveDiplomacy ? 1 : 0);
                        appendAscii(payload, line);
                }

                JNIEnv* jni = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
                if (jni == nullptr)
                        return;
                const jchar none = 0;
                jstring text = jni->NewString(payload.empty() ? &none : &payload[0], (jsize)payload.size());
                if (text == nullptr)
                {
                        jni->ExceptionClear();
                        return;
                }
                jvalue args[1];
                args[0].l = text;
                callActivity("setCheatOverlayPlayers", "(Ljava/lang/String;)V", args);
                jni->DeleteLocalRef(text);
        }

        void setDiplomacy(int indexA, int indexB, bool ally)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr || ThePlayerList == nullptr)
                        return;

                const Int count = ThePlayerList->getPlayerCount();
                if (indexA < 0 || indexA >= count || indexB < 0 || indexB >= count || indexA == indexB)
                        return;
                Player *sideA = ThePlayerList->getNthPlayer(indexA);
                Player *sideB = ThePlayerList->getNthPlayer(indexB);
                if (!GXSinglePlayerCheat::isDiplomacySide(sideA) || !GXSinglePlayerCheat::isDiplomacySide(sideB))
                        return;

                if (ally && GXSinglePlayerCheat::isBetrayed(indexA, indexB))
                {
                        showMessage(L"Diplomacy: a betrayal cannot be forgiven, these sides stay enemies");
                        return;
                }

                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::SET_DIPLOMACY);
                msg->appendIntegerArgument(indexA);
                msg->appendIntegerArgument(indexB);
                msg->appendIntegerArgument(ally ? ALLIES : ENEMIES);

                if (GXSinglePlayerCheat::diplomacyState().liveDiplomacy)
                        return;
                UnicodeString text(L"Diplomacy: ");
                text.concat(sideA->getPlayerDisplayName());
                text.concat(L" and ");
                text.concat(sideB->getPlayerDisplayName());
                text.concat(ally ? L" are now allies" : L" are now enemies");
                if (TheInGameUI != nullptr)
                        TheInGameUI->messageNoFormat(text);
        }

        void setLastManStanding(bool on)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::SET_LAST_MAN_STANDING);
                msg->appendIntegerArgument(on ? 1 : 0);
                showMessage(on ? L"Last side standing is ON: allies must fall too"
                               : L"Last side standing is OFF: an alliance can win together");
        }

        void setLiveDiplomacy(bool on)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::SET_LIVE_DIPLOMACY);
                msg->appendIntegerArgument(on ? 1 : 0);
                showMessage(on ? L"Live diplomacy is ON: computer generals make and break alliances"
                               : L"Live diplomacy is OFF");
        }

        void respondToOffer(bool accept)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr || ThePlayerList == nullptr)
                        return;
                const Int from = GXSinglePlayerCheat::diplomacyState().offerFrom - 1;
                if (from < 0 || from >= ThePlayerList->getPlayerCount())
                        return;
                Player *offering = ThePlayerList->getNthPlayer(from);
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::RESPOND_OFFER);
                msg->appendIntegerArgument(accept ? 1 : 0);
                if (offering != nullptr && TheInGameUI != nullptr)
                {
                        UnicodeString text(L"Diplomacy: ");
                        text.concat(offering->getPlayerDisplayName());
                        text.concat(accept ? L" is now your ally" : L" was turned away");
                        TheInGameUI->messageNoFormat(text);
                }
        }

        // The alliance offer the logic made (live diplomacy) shown or taken down in the overlay:
        // setDiplomacyOffer(index, name, colour), index -1 for none.
        Int s_shownOffer = 0;

        void syncOffer()
        {
                Int offer = GXSinglePlayerCheat::diplomacyState().offerFrom;
                if (TheGameLogic == nullptr || !TheGameLogic->isInGame() || ThePlayerList == nullptr)
                        offer = 0;
                if (offer == s_shownOffer)
                        return;

                Player *offering = (offer > 0 && offer - 1 < ThePlayerList->getPlayerCount())
                        ? ThePlayerList->getNthPlayer(offer - 1) : nullptr;
                std::vector<jchar> name;
                if (offering != nullptr)
                        appendWide(name, offering->getPlayerDisplayName().str());

                JNIEnv* jni = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
                if (jni == nullptr)
                        return;
                const jchar none = 0;
                jstring text = jni->NewString(name.empty() ? &none : &name[0], (jsize)name.size());
                if (text == nullptr)
                {
                        jni->ExceptionClear();
                        return;
                }
                jvalue args[3];
                args[0].i = offering != nullptr ? offer - 1 : -1;
                args[1].l = text;
                args[2].i = offering != nullptr ? (jint)offering->getPlayerColor() : 0;
                if (callActivity("setDiplomacyOffer", "(ILjava/lang/String;I)V", args))
                        s_shownOffer = offering != nullptr ? offer : 0;
                jni->DeleteLocalRef(text);
        }

        // The diplomacy event the logic noted last (GXSinglePlayerCheat::noteEvent), shown as a warning
        // banner: showDiplomacyAlert(kind, A's name, A's colour, B's name, B's colour, C's name, C's colour).
        UnsignedInt s_shownEvent = 0;

        jstring nameOf(JNIEnv *jni, Int index, jint *color)
        {
                std::vector<jchar> name;
                *color = 0;
                Player *player = (ThePlayerList != nullptr && index >= 0 && index < ThePlayerList->getPlayerCount())
                        ? ThePlayerList->getNthPlayer(index) : nullptr;
                if (player != nullptr)
                {
                        appendWide(name, player->getPlayerDisplayName().str());
                        *color = (jint)player->getPlayerColor();
                }
                const jchar none = 0;
                return jni->NewString(name.empty() ? &none : &name[0], (jsize)name.size());
        }

        void syncEvents()
        {
                const GXSinglePlayerCheat::DiplomacyState &state = GXSinglePlayerCheat::diplomacyState();
                if (state.eventSerial < s_shownEvent)
                        s_shownEvent = state.eventSerial;	// a new match cleared the state
                if (state.eventSerial == s_shownEvent)
                        return;
                s_shownEvent = state.eventSerial;
                if (TheGameLogic == nullptr || !TheGameLogic->isInGame())
                        return;

                JNIEnv* jni = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
                if (jni == nullptr)
                        return;
                jint colorA, colorB, colorC;
                jstring a = nameOf(jni, state.eventA, &colorA);
                jstring b = nameOf(jni, state.eventB, &colorB);
                jstring c = nameOf(jni, state.eventC, &colorC);
                if (a != nullptr && b != nullptr && c != nullptr)
                {
                        jvalue args[7];
                        args[0].i = state.eventKind;
                        args[1].l = a;
                        args[2].i = colorA;
                        args[3].l = b;
                        args[4].i = colorB;
                        args[5].l = c;
                        args[6].i = colorC;
                        callActivity("showDiplomacyAlert",
                                "(ILjava/lang/String;ILjava/lang/String;ILjava/lang/String;I)V", args);
                }
                else
                {
                        jni->ExceptionClear();
                }
                if (a != nullptr) jni->DeleteLocalRef(a);
                if (b != nullptr) jni->DeleteLocalRef(b);
                if (c != nullptr) jni->DeleteLocalRef(c);
        }

        void sendGift(int index, int amount)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::GIFT);
                msg->appendIntegerArgument(index);
                msg->appendIntegerArgument(amount);
        }

        void sendBribe(int ally, int target)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::BRIBE_WAR);
                msg->appendIntegerArgument(ally);
                msg->appendIntegerArgument(target);
        }

        // The launcher's diplomacy choice, sent as logic messages once a skirmish match is really
        // running -- so the match's replay carries them as well. Sent again every two seconds until
        // the logic shows it applied: a message sent while the map was still loading was lost (the
        // command list is cleared when the match starts), and live diplomacy never came on.
        UnsignedInt s_lastSettingsFrame = 0;
        bool s_settingsSentThisMatch = false;

        void applyMatchSettings()
        {
                const bool inMatch = TheGameLogic != nullptr && TheGameLogic->isInGame()
                        && !TheGameLogic->isInShellGame() && TheGameLogic->isInSkirmishGame()
                        && !TheGameLogic->isInReplayGame();
                if (!inMatch)
                {
                        s_settingsSentThisMatch = false;
                        return;
                }
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr)
                        return;

                const UnsignedInt frame = TheGameLogic->getFrame();
                if (frame < 2)
                        return;	// still starting
                if (s_settingsSentThisMatch && frame < s_lastSettingsFrame + 2 * LOGICFRAMES_PER_SECOND
                        && frame >= s_lastSettingsFrame)
                        return;	// wait for the last one to land

                const GXSinglePlayerCheat::DiplomacyState &state = GXSinglePlayerCheat::diplomacyState();
                // Live (1) and free (2) run the same live rules; free keeps the cheats.
                const int mode = s_diplomacyMode.load();
                const bool wantLive = mode == 1 || mode == 2;
                const bool wantCheats = mode == 2;
                const bool wantLastSide = s_lastSideStanding.load();
                bool sent = false;
                if (wantLive && (!state.liveDiplomacy || (state.liveCheats != 0) != wantCheats))
                {
                        GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                        msg->appendIntegerArgument(GXSinglePlayerCheat::SET_LIVE_DIPLOMACY);
                        msg->appendIntegerArgument(mode);
                        sent = true;
                }
                if (wantLastSide && !state.lastManStanding)
                {
                        GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                        msg->appendIntegerArgument(GXSinglePlayerCheat::SET_LAST_MAN_STANDING);
                        msg->appendIntegerArgument(1);
                        sent = true;
                }
                if (sent)
                {
                        s_settingsSentThisMatch = true;
                        s_lastSettingsFrame = frame;
                }
        }

        void respondToRequest(bool accept)
        {
                if (!GXSinglePlayerCheat::menuAvailable() || TheMessageStream == nullptr
                        || GXSinglePlayerCheat::diplomacyState().requestKind == GXSinglePlayerCheat::REQUEST_NONE)
                        return;
                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(GXSinglePlayerCheat::RESPOND_REQUEST);
                msg->appendIntegerArgument(accept ? 1 : 0);
        }

        // The pending request (live diplomacy) shown in the overlay or taken down:
        // setDiplomacyRequest(kind, asker's name, colour, target's name, colour, amount); kind 0 = none.
        UnsignedInt s_shownRequestSerial = 0;
        Int s_shownRequestKind = 0;

        void syncRequest()
        {
                const GXSinglePlayerCheat::DiplomacyState &state = GXSinglePlayerCheat::diplomacyState();
                Int kind = state.requestKind;
                if (TheGameLogic == nullptr || !TheGameLogic->isInGame())
                        kind = GXSinglePlayerCheat::REQUEST_NONE;
                if (kind == s_shownRequestKind && (kind == GXSinglePlayerCheat::REQUEST_NONE || state.requestSerial == s_shownRequestSerial))
                        return;

                JNIEnv* jni = static_cast<JNIEnv*>(SDL_GetAndroidJNIEnv());
                if (jni == nullptr)
                        return;
                jint colorFrom = 0, colorTarget = 0;
                jstring from = nameOf(jni, kind != GXSinglePlayerCheat::REQUEST_NONE ? state.requestFrom : -1, &colorFrom);
                jstring target = nameOf(jni, kind == GXSinglePlayerCheat::REQUEST_HELP ? state.requestTarget : -1, &colorTarget);
                if (from != nullptr && target != nullptr)
                {
                        jvalue args[6];
                        args[0].i = kind;
                        args[1].l = from;
                        args[2].i = colorFrom;
                        args[3].l = target;
                        args[4].i = colorTarget;
                        args[5].i = state.requestAmount;
                        if (callActivity("setDiplomacyRequest", "(ILjava/lang/String;ILjava/lang/String;II)V", args))
                        {
                                s_shownRequestKind = kind;
                                s_shownRequestSerial = state.requestSerial;
                        }
                }
                else
                {
                        jni->ExceptionClear();
                }
                if (from != nullptr) jni->DeleteLocalRef(from);
                if (target != nullptr) jni->DeleteLocalRef(target);
        }

        void executeCommand(int command)
        {
                if (TheGameLogic == nullptr || TheMessageStream == nullptr ||
                    TheGameLogic->isInMultiplayerGame())
                {
                        return;
                }

                // Live diplomacy is played without cheats: the cheat commands (0-10) are refused.
                if (command >= 0 && command <= INSTANT_BUILD_ALL_COMMAND && GXSinglePlayerCheat::liveDiplomacyRunning())
                        return;

                if (command == INSTANT_BUILD_ALL_COMMAND)
                {
                        sendInstantBuildAll();
                        return;
                }
                if (command == PLAYERS_REQUEST)
                {
                        pushPlayers();
                        return;
                }
                if (command == LAST_MAN_STANDING_OFF || command == LAST_MAN_STANDING_ON)
                {
                        setLastManStanding(command == LAST_MAN_STANDING_ON);
                        return;
                }
                if (command == OFFER_ACCEPT || command == OFFER_REJECT)
                {
                        respondToOffer(command == OFFER_ACCEPT);
                        return;
                }
                if (command == LIVE_DIPLOMACY_OFF || command == LIVE_DIPLOMACY_ON)
                {
                        setLiveDiplomacy(command == LIVE_DIPLOMACY_ON);
                        return;
                }
                if (command == REQUEST_ACCEPT || command == REQUEST_REJECT)
                {
                        respondToRequest(command == REQUEST_ACCEPT);
                        return;
                }
                if (command >= GIFT_BASE && command < GIFT_END)
                {
                        const int code = command - GIFT_BASE;
                        sendGift(code / 2, (code % 2) == 1 ? 5000 : 1000);
                        return;
                }
                if (command >= BRIBE_BASE && command < BRIBE_END)
                {
                        const int code = command - BRIBE_BASE;
                        sendBribe(code / MAX_PLAYER_COUNT, code % MAX_PLAYER_COUNT);
                        return;
                }
                if (command >= DIPLOMACY_BASE && command < DIPLOMACY_END)
                {
                        const int code = command - DIPLOMACY_BASE;
                        const int pair = code / 2;
                        setDiplomacy(pair / MAX_PLAYER_COUNT, pair % MAX_PLAYER_COUNT, (code % 2) == 1);
                        return;
                }

                GameMessage::Type messageType;

                switch (command)
                {
                        case 0: messageType = GameMessage::MSG_CHEAT_TOGGLE_SPECIAL_POWER_DELAYS; break;
                        case 1: messageType = GameMessage::MSG_CHEAT_SWITCH_TEAMS; break;
                        case 2: messageType = GameMessage::MSG_CHEAT_TOGGLE_HAND_OF_GOD_MODE; break;
                        case 3: messageType = GameMessage::MSG_CHEAT_INSTANT_BUILD; break;
                        case 4: messageType = GameMessage::MSG_CHEAT_DESHROUD; break;
                        case 5: messageType = GameMessage::MSG_CHEAT_ADD_CASH; break;
                        case 6: messageType = GameMessage::MSG_CHEAT_GIVE_ALL_SCIENCES; break;
                        case 7: messageType = GameMessage::MSG_CHEAT_GIVE_SCIENCEPURCHASEPOINTS; break;
                        case 8: messageType = GameMessage::MSG_CHEAT_SHOW_HEALTH; break;
                        case 9: messageType = GameMessage::MSG_CHEAT_TOGGLE_MESSAGE_TEXT; break;
                        default: return;
                }

                TheMessageStream->appendMessage(messageType);
        }
#endif
}

#if !defined(RTS_ZEROHOUR)
namespace
{
        // Mohammad Alwadi 17/12/2026 Generals (original game): its release engine has no MSG_CHEAT_*
        // messages, so the four cheats of its floating button go through the logic-side cheat
        // message (GXSinglePlayerCheat.h) -- replay-safe, refused in multiplayer.
        void executeGeneralsCommand(int command)
        {
                if (TheMessageStream == nullptr || !GXSinglePlayerCheat::menuAvailable())
                        return;

                int cheat;
                const WideChar *text;
                switch (command)
                {
                        case 3: cheat = GXSinglePlayerCheat::TOGGLE_INSTANT_BUILD; text = L"Instant Build toggled"; break;
                        case 4: cheat = GXSinglePlayerCheat::REVEAL_MAP; text = L"Map revealed"; break;
                        case 5: cheat = GXSinglePlayerCheat::ADD_CASH; text = L"+$10,000"; break;
                        case 7: cheat = GXSinglePlayerCheat::ADD_GENERAL_POINT; text = L"+1 General Point"; break;
                        default: return;
                }

                GameMessage *msg = TheMessageStream->appendMessage(GameMessage::MSG_GX_SINGLE_PLAYER_CHEAT);
                msg->appendIntegerArgument(cheat);
                if (TheInGameUI != nullptr)
                        TheInGameUI->messageNoFormat(UnicodeString(text));
        }
}
#endif

namespace AndroidCheatOverlay
{
        void enqueueCommand(int command)
        {
                const bool classic = command >= 0 && command <= 10;
                const bool players = command >= 100 && command <= 109;
                const bool diplomacy = command >= 200 && command < 200 + 16 * 16 * 2;
                const bool gift = command >= 1000 && command < 1000 + 16 * 2;
                const bool bribe = command >= 1100 && command < 1100 + 16 * 16;
                if (!classic && !players && !diplomacy && !gift && !bribe)
                        return;

                std::lock_guard<std::mutex> lock(s_commandMutex);
                s_pendingCommands.push_back(command);
        }

        void pump()
        {
                updateVisibility();
                updateDeselectVisibility();

                std::deque<int> commands;
                {
                        std::lock_guard<std::mutex> lock(s_commandMutex);
                        commands.swap(s_pendingCommands);
                }
                for (int command : commands)
                {
                        if (command == DESELECT_COMMAND)
                        {
                                deselectAll();
                                continue;
                        }
#if defined(RTS_ZEROHOUR)
                        executeCommand(command);
#else
                        executeGeneralsCommand(command);
#endif
                }
#if defined(RTS_ZEROHOUR)
                applyMatchSettings();
                syncOffer();
                syncEvents();
                syncRequest();
#endif
        }
}

#endif // _ALLOW_DEBUG_CHEATS_IN_RELEASE

extern "C" JNIEXPORT jboolean JNICALL
Java_com_generalsx_zerohour_GeneralsZHActivity_nativeCheatOverlayEnabled(
        JNIEnv*, jclass)
{
#if defined(_ALLOW_DEBUG_CHEATS_IN_RELEASE)
        return JNI_TRUE;
#else
        return JNI_FALSE;
#endif
}

extern "C" JNIEXPORT void JNICALL
Java_com_generalsx_zerohour_GeneralsZHActivity_nativeSetDiplomacySettings(
        JNIEnv*, jclass, jint mode, jboolean lastSideStanding)
{
        s_diplomacyMode.store(mode == 1 || mode == 2 ? (int)mode : 0);
        s_lastSideStanding.store(lastSideStanding == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_generalsx_zerohour_GeneralsZHActivity_nativeCheatOverlayCommand(
        JNIEnv*, jclass, jint command)
{
#if defined(_ALLOW_DEBUG_CHEATS_IN_RELEASE)
        AndroidCheatOverlay::enqueueCommand(static_cast<int>(command));
#else
        (void)command;
#endif
}

#endif // __ANDROID__
