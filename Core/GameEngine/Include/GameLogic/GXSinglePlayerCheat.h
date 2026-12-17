/*
**	Command & Conquer Generals Zero Hour(tm)
**	Copyright 2025 Electronic Arts Inc.
**
**	This program is free software: you can redistribute it and/or modify
**	it under the terms of the GNU General Public License as published by
**	the Free Software Foundation, either version 3 of the License, or
**	(at your option) any later version.
**
**	This program is distributed in the hope that it will be useful,
**	but WITHOUT ANY WARRANTY; without even the implied warranty of
**	MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
**	GNU General Public License for more details.
**
**	You should have received a copy of the GNU General Public License
**	along with this program.  If not, see <http://www.gnu.org/licenses/>.
*/

// GeneralsX @feature Android port 13/11/2026 Cheats for games against the computer only (campaign,
// skirmish, Generals' Challenge), asked for by a player. The menu (CheatMenu.cpp) sends
// MSG_GX_SINGLE_PLAYER_CHEAT, and the game logic applies it (GameLogicDispatch.cpp): so the cheat is
// part of the game's record and a replay of the game repeats it. The logic refuses it whenever the
// game has more than one human player, live or in a replay, so a network game can never take one.
#pragma once

#include <cstring>

#include "Common/NameKeyGenerator.h"
#include "Common/Player.h"
#include "Common/PlayerList.h"
#include "GameLogic/GameLogic.h"

namespace GXSinglePlayerCheat
{
enum Cheat
{
	ADD_CASH = 0,          ///< +10000 money
	TOGGLE_INSTANT_BUILD,  ///< every unit, building and upgrade done at once (Player::buildsInstantly)
	REVEAL_MAP,            ///< the whole map revealed
	ADD_GENERAL_POINT,     ///< one General's point (science purchase point)
	// GeneralsX @feature Android port 09/12/2026 Sent by the floating cheat button (AndroidCheatOverlay).
	INSTANT_BUILD_ALL,     ///< instant build for every side, computer players included (on, or off if all have it)
	SET_DIPLOMACY,         ///< arguments 1 and 2: two player indexes, argument 3: ENEMIES or ALLIES; set both ways
	SET_LAST_MAN_STANDING, ///< argument 1: 1 on, 0 off; victory only for the last side standing, allies included
	SET_LIVE_DIPLOMACY,    ///< argument 1: 1 on, 0 off; computer players make and break alliances (VictoryConditions.cpp)
	RESPOND_OFFER,         ///< argument 1: 1 accept, 0 reject the pending alliance offer to the human player
	GIFT,                  ///< argument 1: a computer player's index, argument 2: amount of the sender's money
	BRIBE_WAR,             ///< argument 1: a computer ally's index, argument 2: the side it is paid to declare war on
	RESPOND_REQUEST,       ///< argument 1: 1 accept, 0 reject the pending request to the human player
	COUNT
};

/// True when every playable side still in the game already builds instantly: then INSTANT_BUILD_ALL
/// turns it off for all, else on for all. One definition for the logic and the on-screen message.
inline Bool allSidesBuildInstantly()
{
	if (ThePlayerList == nullptr)
		return FALSE;
	Int sides = 0;
	for (Int i = 0; i < ThePlayerList->getPlayerCount(); ++i)
	{
		const Player *player = ThePlayerList->getNthPlayer(i);
		if (player == nullptr || player == ThePlayerList->getNeutralPlayer() || !player->isPlayableSide()
			|| !player->isPlayerActive())
			continue;
		++sides;
		if (!player->buildsInstantly())
			return FALSE;
	}
	return sides > 0;
}

/// GeneralsX @feature Android port 09/12/2026 Diplomacy state of the current match, kept by the logic
/// (same on every replay): the "last side standing" rule (VictoryConditions) and betrayals -- a human
/// who destroys BETRAYAL_KILLS objects of an ally makes that ally an enemy for good (Object::scoreTheKill),
/// and SET_DIPLOMACY then refuses to make the pair allies again. Cleared with every new match
/// (VictoryConditions::reset). Not kept in save games.
enum
{
	BETRAYAL_KILLS = 3,
	/// Losses an ally suffers this soon after the alliance began are not a betrayal: shells already
	/// in the air and defences still firing when a fight is turned into an alliance used to make the
	/// player a "traitor" within seconds.
	BETRAYAL_GRACE_SECONDS = 30
};

/// Live diplomacy's relationship meter: each computer player's opinion of the human, 0-100.
/// Above OPINION_OFFER it offers an alliance; an ally below OPINION_BREAK ends the alliance.
enum
{
	OPINION_OFFER = 80,
	OPINION_BREAK = 50,
	OPINION_START_ALLY = 70,
	OPINION_START_ENEMY = 30,
	OPINION_PER_1000_GIFT = 5,		///< each 1,000 given
	OPINION_ALLY_LOSS = 5,			///< the human destroyed a unit or building of this ally
	OPINION_ENEMY_HIT = 1,			///< the human destroyed something of one of its enemies
	OPINION_DIPLOMACY_SHIFT = 15,	///< the human allied with its friend (+), or made war on its friend /
									///< allied with its enemy while being its ally (-)
	OPINION_REJECTED = 10,			///< its alliance offer was turned down
	BRIBE_COST = 5000,
	BRIBE_MIN_OPINION = 70,

	// Requests (live diplomacy, VictoryConditions.cpp): help against an enemy, money, a paid truce.
	REQUEST_CHANCE = 35,			///< percent, at each check with no offer or request pending
	REQUEST_SECONDS = 30,			///< time to answer
	HELP_KILLS = 5,					///< units or buildings of the enemy to destroy...
	HELP_SECONDS = 360,				///< ...in this time (6 minutes)
	REQUEST_AMOUNT = 2000,			///< money asked, or paid for a truce
	POOR_ALLY_MONEY = 1000,			///< an ally under this asks for money
	TRUCE_MIN_OPINION = 50,
	TRUCE_MIN_MONEY = 3000,
	OPINION_HELP_DONE = 15,
	OPINION_HELP_FAILED = 10,
	OPINION_HELP_REFUSED = 5,
	OPINION_MONEY_GIVEN = 12,
	OPINION_MONEY_REFUSED = 8,
	OPINION_TRUCE_ACCEPTED = 10,
	OPINION_TRUCE_REFUSED = 5
};

enum DiplomacyRequest
{
	REQUEST_NONE = 0,
	REQUEST_HELP = 1,		///< requestFrom asks the human to destroy HELP_KILLS of requestTarget's things
	REQUEST_MONEY = 2,		///< requestFrom asks the human for requestAmount
	REQUEST_TRUCE = 3		///< requestFrom (an enemy) pays requestAmount for a truce (neutral both ways)
};

struct DiplomacyState
{
	Bool lastManStanding;
	UnsignedByte allyKills[MAX_PLAYER_COUNT][MAX_PLAYER_COUNT];	///< [killer][victim]
	Bool betrayed[MAX_PLAYER_COUNT][MAX_PLAYER_COUNT];

	// Live diplomacy (VictoryConditions.cpp, gxUpdateLiveDiplomacy).
	Bool liveDiplomacy;
	Bool liveCheats;										///< free diplomacy: the same live rules, with cheats allowed
	UnsignedInt nextLiveCheckFrame;
	Int offerFrom;											///< player index + 1 offering the human an alliance; 0 = none
	UnsignedInt offerExpireFrame;
	UnsignedInt offerCooldown[MAX_PLAYER_COUNT];			///< no new offer from that side before this frame
	UnsignedInt allianceFrame[MAX_PLAYER_COUNT][MAX_PLAYER_COUNT];	///< when the pair became allies

	// The last diplomacy event, for the overlay's warning banner (AndroidCheatOverlay syncEvents):
	// a new serial means a new event. Sides are player indexes, -1 for none.
	UnsignedInt eventSerial;
	Int eventKind;
	Int eventA;
	Int eventB;
	Int eventC;

	Int opinion[MAX_PLAYER_COUNT];			///< [computer player] opinion of the human, 0-100
	Bool opinionKnown[MAX_PLAYER_COUNT];

	// The pending request to the human (DiplomacyRequest); requestSerial grows with each new one.
	Int requestKind;
	Int requestFrom;						///< player index
	Int requestTarget;						///< player index, for REQUEST_HELP
	Int requestAmount;
	UnsignedInt requestExpireFrame;
	UnsignedInt requestSerial;

	// An accepted request for help, under way: helpFrom is the index + 1 (0 = none).
	Int helpFrom;
	Int helpTarget;
	Int helpKills;
	UnsignedInt helpDeadline;
};

enum DiplomacyEvent
{
	EVENT_BETRAYAL = 1,			///< A betrayed its ally B (live diplomacy)
	EVENT_ALLIANCE_BROKEN = 2,	///< the alliance of A and B collapsed
	EVENT_COALITION = 3,		///< A and B allied against C
	EVENT_BETRAYAL_KILLS = 4,	///< A destroyed too much of its ally B: enemies for good
	EVENT_ALLIANCE_ENDED = 5,	///< computer player A ended its alliance with B (opinion fell below OPINION_BREAK)
	EVENT_WAR_BOUGHT = 6		///< A was paid to declare war on B
};

inline DiplomacyState &diplomacyState()
{
	static DiplomacyState s_state;	// zero-initialized
	return s_state;
}

inline void resetDiplomacyState()
{
	memset(&diplomacyState(), 0, sizeof(DiplomacyState));
}

inline Bool isBetrayed(Int a, Int b)
{
	if (a < 0 || b < 0 || a >= MAX_PLAYER_COUNT || b >= MAX_PLAYER_COUNT)
		return FALSE;
	return diplomacyState().betrayed[a][b] || diplomacyState().betrayed[b][a];
}

inline void noteEvent(Int kind, const Player *a, const Player *b, const Player *c = nullptr)
{
	DiplomacyState &state = diplomacyState();
	++state.eventSerial;
	state.eventKind = kind;
	state.eventA = a != nullptr ? a->getPlayerIndex() : -1;
	state.eventB = b != nullptr ? b->getPlayerIndex() : -1;
	state.eventC = c != nullptr ? c->getPlayerIndex() : -1;
}

/// Set a relationship both ways and remember when an alliance began (live diplomacy gives a new
/// alliance some time before it may break).
inline void setSidesRelationship(Player *a, Player *b, Relationship r)
{
	a->setPlayerRelationship(b, r);
	b->setPlayerRelationship(a, r);
	const Int ia = a->getPlayerIndex();
	const Int ib = b->getPlayerIndex();
	if (ia >= 0 && ib >= 0 && ia < MAX_PLAYER_COUNT && ib < MAX_PLAYER_COUNT && TheGameLogic != nullptr)
	{
		const UnsignedInt since = (r == ALLIES) ? TheGameLogic->getFrame() : 0;
		diplomacyState().allianceFrame[ia][ib] = since;
		diplomacyState().allianceFrame[ib][ia] = since;
	}
}

/// The match goes on while more than one side is undefeated, allies or not: with "last side
/// standing", and with live diplomacy (an alliance victory would end the match before any betrayal).
inline Bool lastSideStandingRule()
{
	return diplomacyState().lastManStanding || diplomacyState().liveDiplomacy;
}

/// A computer player's opinion of the human (0-100), first set from their relationship.
inline Int &opinionOf(const Player *computer, const Player *human)
{
	DiplomacyState &state = diplomacyState();
	const Int i = computer->getPlayerIndex();
	if (!state.opinionKnown[i])
	{
		state.opinionKnown[i] = TRUE;
		const Relationship r = computer->getRelationship(human->getDefaultTeam());
		state.opinion[i] = r == ALLIES ? OPINION_START_ALLY : r == ENEMIES ? OPINION_START_ENEMY : 50;
	}
	return state.opinion[i];
}

inline void changeOpinion(const Player *computer, const Player *human, Int delta)
{
	if (computer == nullptr || human == nullptr || computer->getPlayerIndex() < 0
		|| computer->getPlayerIndex() >= MAX_PLAYER_COUNT)
		return;
	Int &value = opinionOf(computer, human);
	value += delta;
	if (value < 0)
		value = 0;
	if (value > 100)
		value = 100;
}

inline void setOpinion(const Player *computer, const Player *human, Int value)
{
	changeOpinion(computer, human, value - opinionOf(computer, human));
}

/// GeneralsX @feature Android port 17/12/2026 How the human's diplomacy moves the other computer
/// players' opinions, after the human and `computer` became `r` (live diplomacy):
///  - allying with a side raises the opinion of that side's friends;
///  - an ally of the human whose enemy the human just allied with thinks less of the human;
///  - declaring war on a side lowers the opinion of that side's friends, even the human's allies.
inline void opinionAfterDiplomacy(Player *human, Player *computer, Relationship r)
{
	if (ThePlayerList == nullptr || !diplomacyState().liveDiplomacy)
		return;
	for (Int n = 0; n < ThePlayerList->getPlayerCount(); ++n)
	{
		const Player *other = ThePlayerList->getNthPlayer(n);
		if (other == nullptr || other == computer || other == human || other->getPlayerType() != PLAYER_COMPUTER
			|| other == ThePlayerList->getNeutralPlayer() || !other->isPlayableSide() || !other->isPlayerActive())
			continue;
		const Relationship withComputer = other->getRelationship(computer->getDefaultTeam());
		if (r == ALLIES)
		{
			if (withComputer == ALLIES)
				changeOpinion(other, human, OPINION_DIPLOMACY_SHIFT);
			else if (withComputer == ENEMIES && other->getRelationship(human->getDefaultTeam()) == ALLIES)
				changeOpinion(other, human, -(Int)OPINION_DIPLOMACY_SHIFT);
		}
		else if (r == ENEMIES && withComputer == ALLIES)
		{
			changeOpinion(other, human, -(Int)OPINION_DIPLOMACY_SHIFT);
		}
	}
}

/// Mohammad Alwadi 17/12/2026 Live diplomacy is a way to play without cheats: while it runs, every
/// cheat is refused -- by the logic (GameLogicDispatch, CommandXlat), not only hidden from the menus.
/// Free diplomacy runs the very same live rules but keeps the cheats (liveCheats), so this is true
/// only for live diplomacy without cheats: every caller uses it to refuse a cheat.
inline Bool liveDiplomacyRunning()
{
	return diplomacyState().liveDiplomacy && !diplomacyState().liveCheats;
}

/// The GX cheat messages that are cheats (the rest are diplomacy, allowed in live diplomacy).
inline Bool isCheat(Int cheat)
{
	return cheat == ADD_CASH || cheat == TOGGLE_INSTANT_BUILD || cheat == REVEAL_MAP
		|| cheat == ADD_GENERAL_POINT || cheat == INSTANT_BUILD_ALL;
}

/// What turning a request down costs in the asker's opinion of the human.
inline Int requestRefusalCost(Int kind)
{
	return kind == REQUEST_HELP ? OPINION_HELP_REFUSED
		: kind == REQUEST_MONEY ? OPINION_MONEY_REFUSED
		: kind == REQUEST_TRUCE ? OPINION_TRUCE_REFUSED : 0;
}

/// The sides the diplomacy menu lists and can change: playable, still in the game, not an observer.
inline Bool isDiplomacySide(const Player *player)
{
	return player != nullptr && ThePlayerList != nullptr && player != ThePlayerList->getNeutralPlayer()
		&& player->isPlayableSide() && player->isPlayerActive();
}

/// Human players who play. Every skirmish and network game also has the "ReplayObserver" player,
/// flagged human (GameLogic::startNewGame), and a network game may have human observers: neither
/// counts (owner's skirmish, 14/11: counted, it hid the menu).
inline Int humanPlayers()
{
	static const NameKeyType observerKey = NAMEKEY("ReplayObserver");
	Int humans = 0;
	if (ThePlayerList)
		for (Int i = 0; i < ThePlayerList->getPlayerCount(); ++i)
		{
			const Player *player = ThePlayerList->getNthPlayer(i);
			if (player && player->getPlayerType() == PLAYER_HUMAN && !player->isPlayerObserver()
				&& player->getPlayerNameKey() != observerKey)
				++humans;
		}
	return humans;
}

/// The logic's test, the same live and in a replay of the game.
inline Bool allowedInLogic()
{
	return TheGameLogic && !TheGameLogic->isInMultiplayerGame() && humanPlayers() <= 1;
}

/// The menu's test: a game being played (not watched) against the computer.
inline Bool menuAvailable()
{
	return TheGameLogic && TheGameLogic->isInGame() && !TheGameLogic->isInShellGame()
		&& !TheGameLogic->isInReplayGame() && allowedInLogic();
}

/// The cheat menu in the game's options (CheatMenu.cpp): as menuAvailable, but never in live diplomacy.
inline Bool cheatsAllowed()
{
	return menuAvailable() && !liveDiplomacyRunning();
}
}
