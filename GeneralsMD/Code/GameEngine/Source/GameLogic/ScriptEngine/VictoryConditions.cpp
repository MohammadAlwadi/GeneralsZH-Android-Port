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

////////////////////////////////////////////////////////////////////////////////
//																																						//
//  (c) 2001-2003 Electronic Arts Inc.																				//
//																																						//
////////////////////////////////////////////////////////////////////////////////

// FILE: VictoryConditions.cpp //////////////////////////////////////////////////////
// Generals multiplayer victory condition specifications
// Author: Matthew D. Campbell, February 2002

#include "PreRTS.h"	// This must go first in EVERY cpp file in the GameEngine

#include "Common/AudioEventRTS.h"
#include "Common/GameAudio.h"
#include "Common/GameCommon.h"
#include "Common/GameEngine.h"
#include "Common/GameUtility.h"
#include "Common/KindOf.h"
#include "Common/PlayerList.h"
#include "Common/Player.h"
#include "Common/PlayerTemplate.h"
#include "Common/Radar.h"
#include "Common/Recorder.h"

#include "GameClient/InGameUI.h"
#include "GameClient/Diplomacy.h"
#include "GameClient/GameText.h"
#include "GameClient/GUICallbacks.h"
#include "GameClient/MessageBox.h"
#include "GameClient/GameClient.h"
#include "GameLogic/GameLogic.h"
#include "GameLogic/PartitionManager.h"
#include "GameLogic/ScriptActions.h"
#include "GameLogic/VictoryConditions.h"
#include "GameLogic/GXSinglePlayerCheat.h"
#include "GameLogic/LogicRandomValue.h"
#include "GameLogic/Object.h"
#include "Common/ThingTemplate.h"
#include <cstring>
#include <vector>
#include "GameNetwork/GameInfo.h"
#include "GameNetwork/NetworkDefs.h"


//-------------------------------------------------------------------------------------------------
#define ISSET(x) (m_victoryConditions & VICTORY_##x)

//-------------------------------------------------------------------------------------------------
VictoryConditionsInterface *TheVictoryConditions = nullptr;

//-------------------------------------------------------------------------------------------------
inline static Bool areAllies(const Player *p1, const Player *p2)
{
	if (p1 != p2 &&
		p1->getRelationship(p2->getDefaultTeam()) == ALLIES &&
		p2->getRelationship(p1->getDefaultTeam()) == ALLIES)
		return true;

	return false;
}

//-------------------------------------------------------------------------------------------------
class VictoryConditions : public VictoryConditionsInterface
{
public:
	VictoryConditions();

	virtual void init() override;
	virtual void reset() override;
	virtual void update() override;

	virtual Bool hasAchievedVictory(Player *player) override;					///< has a specific player and his allies won?
	virtual Bool hasBeenDefeated(Player *player) override;							///< has a specific player and his allies lost?
	virtual Bool hasSinglePlayerBeenDefeated(Player *player) override;	///< has a specific player lost?

	virtual void cachePlayerPtrs() override;											///< players have been created - cache the ones of interest

	virtual Bool isLocalAlliedVictory() override;								///< convenience function
	virtual Bool isLocalAlliedDefeat() override;									///< convenience function
	virtual Bool isLocalDefeat() override;												///< convenience function
	virtual Bool amIObserver() override { return m_isObserver;} 	///< Am I an observer?( need this for scripts )
	virtual UnsignedInt getEndFrame() override { return m_endFrame; }	///< on which frame was the game effectively over?
private:
	Player* findFirstUndefeatedPlayer(); ///< Find the first player that has not been defeated.
	void markAllianceVictorious(Player* victoriousPlayer); ///< Mark the victorious player and his allies as victorious.
	Bool multipleAlliancesExist(); ///< Are there multiple alliances still alive?

	Player*				m_players[MAX_PLAYER_COUNT];
	Int						m_localSlotNum;
	UnsignedInt		m_endFrame;
	Bool					m_isDefeated[MAX_PLAYER_COUNT];
	Bool					m_isVictorious[MAX_PLAYER_COUNT];
	Bool					m_localPlayerDefeated;												///< prevents condition from being signaled each frame
	Bool					m_singleAllianceRemaining;										///< prevents condition from being signaled each frame
	Bool					m_isObserver;
};

//-------------------------------------------------------------------------------------------------
VictoryConditionsInterface * createVictoryConditions()
{
	// only one created, so no MemoryPool usage
	return NEW VictoryConditions;
}

//-------------------------------------------------------------------------------------------------
VictoryConditions::VictoryConditions()
{
	reset();
}

//-------------------------------------------------------------------------------------------------
void VictoryConditions::init()
{
	reset();
}

//-------------------------------------------------------------------------------------------------
void VictoryConditions::reset()
{
	for (Int i=0; i<MAX_PLAYER_COUNT; ++i)
	{
		m_players[i] = nullptr;
		m_isDefeated[i] = false;
		m_isVictorious[i] = false;
	}
	m_localSlotNum = -1;

	m_localPlayerDefeated = false;
	m_singleAllianceRemaining = false;
	m_isObserver = false;
	m_endFrame = 0;

	m_victoryConditions = VICTORY_NOBUILDINGS | VICTORY_NOUNITS;

	// GeneralsX: the cheat menu's diplomacy state belongs to one match.
	GXSinglePlayerCheat::resetDiplomacyState();
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::multipleAlliancesExist()
{
	Player* alive = nullptr;

	// GeneralsX @feature Android port 09/12/2026 "Last side standing" (cheat menu, diplomacy): the
	// match goes on while more than one side is undefeated, allies or not.
	if (GXSinglePlayerCheat::lastSideStandingRule())
	{
		Int undefeated = 0;
		for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
		{
			if (m_players[i] && !hasSinglePlayerBeenDefeated(m_players[i]))
				++undefeated;
		}
		return undefeated > 1;
	}

	for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
	{
		Player* player = m_players[i];

		if (player && !hasSinglePlayerBeenDefeated(player))
		{
			if (alive)
			{
				// check to verify they are on the same team
				if (!areAllies(alive, player))
				{
					return true;
				}
			}
			else
			{
				alive = player; // save this pointer to check against
			}
		}
	}

	return false;
}

//-------------------------------------------------------------------------------------------------
// GeneralsX @feature Android port 17/12/2026 Live diplomacy (cheat menu, diplomacy section), driven
// by a relationship meter: each computer player's opinion of the human, 0-100
// (GXSinglePlayerCheat::opinionOf). The human moves it: gifts of money raise it (GIFT), destroying
// the computer player's units and buildings lowers it, destroying its enemies' raises it
// (Object::scoreTheKill). Every LIVE_CHECK_SECONDS, once LIVE_START_SECONDS have passed:
//   - the meters drift one point towards 50;
//   - a computer ally whose opinion fell under OPINION_BREAK ends the alliance;
//   - else the computer enemy with the best opinion over OPINION_OFFER offers an alliance, answered
//     from the overlay within OFFER_SECONDS (RESPOND_OFFER).
// New alliances are safe for GRACE_SECONDS. No strength comparison and no computer-vs-computer
// politics: those change only when the human pays for them (BRIBE_WAR). All of it is logic, so a
// replay repeats it. Single-human skirmish games only.
enum
{
	LIVE_CHECK_SECONDS = 40,
	LIVE_START_SECONDS = 300,	// the computer builds faster than a player: give the player five minutes
	OFFER_SECONDS = 30,
	OFFER_COOLDOWN_SECONDS = 180,
	BETRAYER_OFFER_COOLDOWN_SECONDS = 600,	// a side that ended the alliance does not come back offering soon
	GRACE_SECONDS = 180
};

static Relationship gxRelation(const Player *a, const Player *b)
{
	return a->getRelationship(b->getDefaultTeam());
}

static Bool gxIsComputer(const Player *p)
{
	return p->getPlayerType() == PLAYER_COMPUTER;
}

static Bool gxGracePassed(const Player *a, const Player *b, UnsignedInt frame)
{
	const UnsignedInt since = GXSinglePlayerCheat::diplomacyState().allianceFrame[a->getPlayerIndex()][b->getPlayerIndex()];
	return frame >= since + GRACE_SECONDS * LOGICFRAMES_PER_SECOND;
}

static void gxAnnounce(Player *a, const WideChar *middle, Player *b, const WideChar *end)
{
	if (TheInGameUI == nullptr)
		return;
	UnicodeString text(L"Diplomacy: ");
	text.concat(a->getPlayerDisplayName());
	text.concat(middle);
	if (b != nullptr)
		text.concat(b->getPlayerDisplayName());
	text.concat(end);
	TheInGameUI->messageNoFormat(text);
}

/// Set a and b to r both ways, then let every computer player re-pick its target; two sides made
/// enemies turn on each other, and units still fighting a new ally get new orders.
static void gxSetRelation(Player *a, Player *b, Relationship r)
{
	GXSinglePlayerCheat::setSidesRelationship(a, b, r);
	for (Int n = 0; n < ThePlayerList->getPlayerCount(); ++n)
	{
		Player *player = ThePlayerList->getNthPlayer(n);
		if (player == nullptr)
			continue;
		Player *preferred = nullptr;
		if (r == ENEMIES)
			preferred = player == a ? b : player == b ? a : nullptr;
		player->gxDiplomacyChanged(preferred);
	}
	if (r == ALLIES)
		Player::gxReleaseAllianceTargets(a, b);
}

/// The human player, found by type (never the local player: the logic must run the same in a replay).
static Player *gxFindHuman()
{
	for (Int i = 0; i < ThePlayerList->getPlayerCount(); ++i)
	{
		Player *player = ThePlayerList->getNthPlayer(i);
		if (GXSinglePlayerCheat::isDiplomacySide(player) && player->getPlayerType() == PLAYER_HUMAN)
			return player;
	}
	return nullptr;
}

static void gxUpdateLiveDiplomacy()
{
	GXSinglePlayerCheat::DiplomacyState &state = GXSinglePlayerCheat::diplomacyState();
	if (!state.liveDiplomacy || TheGameLogic == nullptr || !TheGameLogic->isInGame()
		|| !TheGameLogic->isInSkirmishGame() || !GXSinglePlayerCheat::allowedInLogic())
		return;

	const UnsignedInt frame = TheGameLogic->getFrame();

	// An offer not answered in time is withdrawn.
	if (state.offerFrom != 0 && frame >= state.offerExpireFrame)
	{
		const Int from = state.offerFrom - 1;
		state.offerFrom = 0;
		if (from >= 0 && from < MAX_PLAYER_COUNT)
		{
			state.offerCooldown[from] = frame + OFFER_COOLDOWN_SECONDS * LOGICFRAMES_PER_SECOND;
			Player *offering = ThePlayerList->getNthPlayer(from);
			if (offering != nullptr)
				gxAnnounce(offering, L" withdrew the offer of alliance", nullptr, L"");
		}
	}

	// A request not answered in time counts as turned down.
	if (state.requestKind != GXSinglePlayerCheat::REQUEST_NONE && frame >= state.requestExpireFrame)
	{
		Player *asker = ThePlayerList->getNthPlayer(state.requestFrom);
		Player *human = gxFindHuman();
		if (asker != nullptr && human != nullptr)
		{
			GXSinglePlayerCheat::changeOpinion(asker, human, -GXSinglePlayerCheat::requestRefusalCost(state.requestKind));
			gxAnnounce(asker, L" got no answer to its request", nullptr, L"");
		}
		state.requestKind = GXSinglePlayerCheat::REQUEST_NONE;
	}

	// Help promised and not delivered in time.
	if (state.helpFrom != 0 && frame >= state.helpDeadline)
	{
		Player *asker = ThePlayerList->getNthPlayer(state.helpFrom - 1);
		Player *human = gxFindHuman();
		state.helpFrom = 0;
		if (asker != nullptr && human != nullptr)
		{
			GXSinglePlayerCheat::changeOpinion(asker, human, -(Int)GXSinglePlayerCheat::OPINION_HELP_FAILED);
			gxAnnounce(asker, L": the help you promised never came", nullptr, L"");
		}
	}

	if (frame < state.nextLiveCheckFrame)
		return;
	state.nextLiveCheckFrame = frame + LIVE_CHECK_SECONDS * LOGICFRAMES_PER_SECOND;
	if (frame < (UnsignedInt)(LIVE_START_SECONDS * LOGICFRAMES_PER_SECOND))
		return;

	std::vector<Player *> computers;
	Player *human = nullptr;
	for (Int i = 0; i < ThePlayerList->getPlayerCount(); ++i)
	{
		Player *player = ThePlayerList->getNthPlayer(i);
		if (!GXSinglePlayerCheat::isDiplomacySide(player))
			continue;
		if (gxIsComputer(player))
			computers.push_back(player);
		else if (player->getPlayerType() == PLAYER_HUMAN && human == nullptr)
			human = player;
	}
	if (human == nullptr || computers.empty())
		return;

	// The meters drift slowly back towards 50: friendship and grudges both need keeping up.
	for (size_t i = 0; i < computers.size(); ++i)
	{
		const Int value = GXSinglePlayerCheat::opinionOf(computers[i], human);
		if (value > 50)
			GXSinglePlayerCheat::changeOpinion(computers[i], human, -1);
		else if (value < 50)
			GXSinglePlayerCheat::changeOpinion(computers[i], human, 1);
	}

	// An ally that has come to think too little of the human ends the alliance.
	for (size_t i = 0; i < computers.size(); ++i)
	{
		Player *ally = computers[i];
		if (gxRelation(ally, human) != ALLIES || !gxGracePassed(ally, human, frame)
			|| GXSinglePlayerCheat::opinionOf(ally, human) >= GXSinglePlayerCheat::OPINION_BREAK)
			continue;
		gxSetRelation(ally, human, ENEMIES);
		state.offerCooldown[ally->getPlayerIndex()] = frame + BETRAYER_OFFER_COOLDOWN_SECONDS * LOGICFRAMES_PER_SECOND;
		gxAnnounce(ally, L" has ended the alliance with ", human, L"!");
		GXSinglePlayerCheat::noteEvent(GXSinglePlayerCheat::EVENT_ALLIANCE_ENDED, ally, human);
		return;
	}

	// The enemy that thinks best of the human, if high enough, offers an alliance.
	if (state.offerFrom == 0)
	{
		Player *best = nullptr;
		for (size_t i = 0; i < computers.size(); ++i)
		{
			Player *enemy = computers[i];
			if (gxRelation(enemy, human) == ALLIES
				|| GXSinglePlayerCheat::isBetrayed(enemy->getPlayerIndex(), human->getPlayerIndex())
				|| frame < state.offerCooldown[enemy->getPlayerIndex()]
				|| GXSinglePlayerCheat::opinionOf(enemy, human) <= GXSinglePlayerCheat::OPINION_OFFER)
				continue;
			if (best == nullptr || GXSinglePlayerCheat::opinionOf(enemy, human) > GXSinglePlayerCheat::opinionOf(best, human))
				best = enemy;
		}
		if (best != nullptr)
		{
			state.offerFrom = best->getPlayerIndex() + 1;
			state.offerExpireFrame = frame + OFFER_SECONDS * LOGICFRAMES_PER_SECOND;
			gxAnnounce(best, L" offers ", human, L" an alliance");
			return;
		}
	}

	// GeneralsX @feature Android port 17/12/2026 Requests: now and then a computer player asks the
	// human for something -- an ally for help against an enemy you share, or for money when it is
	// poor; an enemy that has come to think well enough of you pays for a truce. One at a time, never
	// beside an alliance offer, answered from the overlay (RESPOND_REQUEST, GameLogicDispatch.cpp).
	if (state.offerFrom != 0 || state.requestKind != GXSinglePlayerCheat::REQUEST_NONE || state.helpFrom != 0
		|| GameLogicRandomValue(1, 100) > GXSinglePlayerCheat::REQUEST_CHANCE)
		return;

	struct Candidate { Int kind; Player *from; Player *target; };
	std::vector<Candidate> candidates;
	for (size_t i = 0; i < computers.size(); ++i)
	{
		Player *computer = computers[i];
		const Relationship withHuman = gxRelation(computer, human);
		if (withHuman == ALLIES)
		{
			if (computer->getMoney()->countMoney() < (UnsignedInt)GXSinglePlayerCheat::POOR_ALLY_MONEY)
			{
				Candidate c = { GXSinglePlayerCheat::REQUEST_MONEY, computer, nullptr };
				candidates.push_back(c);
			}
			// An enemy both of them are at war with: its current target if it qualifies, else the first.
			Player *target = nullptr;
			Player *current = computer->getCurrentEnemy();
			if (current != nullptr && GXSinglePlayerCheat::isDiplomacySide(current) && current != human
				&& gxRelation(computer, current) == ENEMIES && gxRelation(human, current) == ENEMIES)
				target = current;
			for (Int n = 0; target == nullptr && n < ThePlayerList->getPlayerCount(); ++n)
			{
				Player *other = ThePlayerList->getNthPlayer(n);
				if (GXSinglePlayerCheat::isDiplomacySide(other) && other != human && other != computer
					&& gxRelation(computer, other) == ENEMIES && gxRelation(human, other) == ENEMIES)
					target = other;
			}
			if (target != nullptr)
			{
				Candidate c = { GXSinglePlayerCheat::REQUEST_HELP, computer, target };
				candidates.push_back(c);
			}
		}
		else if (withHuman == ENEMIES
			&& !GXSinglePlayerCheat::isBetrayed(computer->getPlayerIndex(), human->getPlayerIndex())
			&& GXSinglePlayerCheat::opinionOf(computer, human) >= GXSinglePlayerCheat::TRUCE_MIN_OPINION
			&& computer->getMoney()->countMoney() >= (UnsignedInt)GXSinglePlayerCheat::TRUCE_MIN_MONEY)
		{
			Candidate c = { GXSinglePlayerCheat::REQUEST_TRUCE, computer, nullptr };
			candidates.push_back(c);
		}
	}
	if (candidates.empty())
		return;

	const Candidate &pick = candidates[GameLogicRandomValue(0, (Int)candidates.size() - 1)];
	state.requestKind = pick.kind;
	state.requestFrom = pick.from->getPlayerIndex();
	state.requestTarget = pick.target != nullptr ? pick.target->getPlayerIndex() : -1;
	state.requestAmount = GXSinglePlayerCheat::REQUEST_AMOUNT;
	state.requestExpireFrame = frame + GXSinglePlayerCheat::REQUEST_SECONDS * LOGICFRAMES_PER_SECOND;
	++state.requestSerial;
	gxAnnounce(pick.from, pick.kind == GXSinglePlayerCheat::REQUEST_HELP ? L" asks for your help"
		: pick.kind == GXSinglePlayerCheat::REQUEST_MONEY ? L" asks you for money" : L" offers money for a truce",
		nullptr, L"");
}

//-------------------------------------------------------------------------------------------------
void VictoryConditions::update()
{
	gxUpdateLiveDiplomacy();

	if (!TheRecorder->isMultiplayer() || (m_localSlotNum < 0 && !m_isObserver))
		return;

	// Check for a single winning alliance
	if (!m_singleAllianceRemaining)
	{
		if (!multipleAlliancesExist())
		{
			m_singleAllianceRemaining = true; // don't check again
			m_endFrame = TheGameLogic->getFrame();

			Player* victoriousPlayer = findFirstUndefeatedPlayer();

			if (victoriousPlayer)
				markAllianceVictorious(victoriousPlayer);
		}
	}

	// check for player eliminations
	for (Int i=0; i<MAX_PLAYER_COUNT; ++i)
	{
		Player *p = m_players[i];
		if (p && !m_isDefeated[i] && hasSinglePlayerBeenDefeated(p))
		{
			m_isDefeated[i] = true;
			if (TheGameLogic->getFrame() > 1)
			{
				ThePartitionManager->revealMapForPlayerPermanently( p->getPlayerIndex() );
				TheGameClient->updateFakeDrawables();

				TheInGameUI->message("GUI:PlayerHasBeenDefeated", p->getPlayerDisplayName().str() );
				// People are boneheads. Also play a sound
				static AudioEventRTS leftGameSound("GUIMessageReceived");
				TheAudio->addAudioEvent(&leftGameSound);
			}

			for (Int idx = 0; idx < MAX_SLOTS; ++idx)
			{
				AsciiString pName;
				pName.format("player%d", idx);
				if (p->getPlayerNameKey() == NAMEKEY(pName))
				{
					GameSlot *slot = (TheGameInfo)?TheGameInfo->getSlot(idx):nullptr;
					if (slot && slot->isAI())
					{
						DEBUG_LOG(("Marking AI player %s as defeated", pName.str()));
						slot->setLastFrameInGame(TheGameLogic->getFrame());
					}
				}
			}

			// destroy any remaining units (infantry if its a short game, for example)
			p->killPlayer();
			PopulateInGameDiplomacyPopup();
		}
	}

	// Check if the local player has been eliminated
	if (!m_localPlayerDefeated && !m_isObserver)
	{
		Player *localPlayer = m_players[m_localSlotNum];
		if (hasSinglePlayerBeenDefeated(localPlayer))
		{
			if (!m_singleAllianceRemaining)
			{
				//MessageBoxOk(TheGameText->fetch("GUI:Defeat"), TheGameText->fetch("GUI:LocalDefeat"), nullptr);
			}
			m_localPlayerDefeated = true;	// don't check again
			TheRadar->forceOn(localPlayer->getPlayerIndex(), TRUE);
			SetInGameChatType( INGAME_CHAT_EVERYONE ); // can't chat to allies after death.  Only to other observers.
		}
	}
}

//-------------------------------------------------------------------------------------------------
Player* VictoryConditions::findFirstUndefeatedPlayer()
{
	for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
	{
		Player* player = m_players[i];
		if (player && !hasSinglePlayerBeenDefeated(player))
			return player;
	}

	return nullptr;
}

// TheSuperHackers @bugfix Stubbjax 11/02/2026 This marks the player and any allies as victorious, including
// defeated allies. This also ensures players retain their victorious status if their assets are destroyed
// after the victory conditions are met (e.g. when quitting the game prior to the victory screen).
//-------------------------------------------------------------------------------------------------
void VictoryConditions::markAllianceVictorious(Player* victoriousPlayer)
{
	// GeneralsX: with "last side standing" only the survivor has won, not its (defeated) allies.
	if (GXSinglePlayerCheat::lastSideStandingRule())
	{
		for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
		{
			if (m_players[i] == victoriousPlayer)
				m_isVictorious[i] = true;
		}
		return;
	}

	for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
	{
		Player* player = m_players[i];
		if (player == victoriousPlayer || (player && areAllies(player, victoriousPlayer)))
			m_isVictorious[i] = true;
	}
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::hasAchievedVictory(Player *player)
{
	if (!player)
		return false;

	if (!m_singleAllianceRemaining)
		return false;

	for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
	{
		if (player == m_players[i])
		{
			if (m_isVictorious[i])
				return true;

			break;
		}
	}

	return false;
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::hasBeenDefeated(Player *player)
{
	if (!player)
		return false;

	if (!m_singleAllianceRemaining)
		return false;

	for (Int i = 0; i < MAX_PLAYER_COUNT; ++i)
	{
		if (player == m_players[i])
		{
			if (m_isDefeated[i])
				return true;

			break;
		}
	}

	return false;
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::hasSinglePlayerBeenDefeated(Player *player)
{
	if (!player)
		return false;

	KindOfMaskType mask;
	mask.set(KINDOF_MP_COUNT_FOR_VICTORY);

	if ( ISSET(NOUNITS) && ISSET(NOBUILDINGS) )
	{
		if ( !player->hasAnyObjects() )
		{
			return true;
		}
	}
	else if ( ISSET(NOUNITS) )
	{
		if ( !player->hasAnyUnits() )
		{
			return true;
		}
	}
	else if ( ISSET(NOBUILDINGS) )
	{
		if ( !player->hasAnyBuildings(mask) )
		{
			return true;
		}
	}

	return false;
}

//-------------------------------------------------------------------------------------------------
void VictoryConditions::cachePlayerPtrs()
{
	if (!TheRecorder->isMultiplayer())
		return;

	Int playerCount = 0;
	const PlayerTemplate *civTemplate = ThePlayerTemplateStore->findPlayerTemplate( NAMEKEY("FactionCivilian") );
	for (Int i=0; i<MAX_PLAYER_COUNT; ++i)
	{
		Player *player = ThePlayerList->getNthPlayer(i);
		DEBUG_LOG(("Checking whether to cache player %d - [%ls], house [%ls]", i, player?player->getPlayerDisplayName().str():L"<NOBODY>", (player&&player->getPlayerTemplate())?player->getPlayerTemplate()->getDisplayName().str():L"<NONE>"));
		if (player && player != ThePlayerList->getNeutralPlayer() && player->getPlayerTemplate() && player->getPlayerTemplate() != civTemplate && !player->isPlayerObserver())
		{
			DEBUG_LOG(("Caching player"));
			m_players[playerCount] = player;
			if (m_players[playerCount]->isLocalPlayer())
				m_localSlotNum = playerCount;
			++playerCount;
		}
	}
	while (playerCount < MAX_PLAYER_COUNT)
	{
		m_players[playerCount++] = nullptr;
	}

	if (m_localSlotNum < 0)
	{
		m_localPlayerDefeated = true;	// if we have no local player, don't check for defeat
		m_isObserver = true;
	}
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::isLocalAlliedVictory()
{
	if (m_isObserver)
		return false;

	return (hasAchievedVictory(m_players[m_localSlotNum]));
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::isLocalAlliedDefeat()
{
	if (m_isObserver)
		return m_singleAllianceRemaining;

	return (hasBeenDefeated(m_players[m_localSlotNum]));
}

//-------------------------------------------------------------------------------------------------
Bool VictoryConditions::isLocalDefeat()
{
	if (m_isObserver)
		return FALSE;

	return (m_localPlayerDefeated);
}



