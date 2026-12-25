/**
 * JSDoc data shapes matching the Krikbuzz Live backend REST and WebSocket contracts.
 *
 * @typedef {Object} UserDto
 * @property {string} id
 * @property {string} email
 * @property {string} name
 * @property {"FAN"|"ADMIN"} role
 *
 * @typedef {Object} AuthResponse
 * @property {string} token
 * @property {UserDto} user
 *
 * @typedef {Object} MatchSummaryDto
 * @property {string} id
 * @property {string} title
 * @property {string} teamA
 * @property {string} teamB
 * @property {string} status
 * @property {number} oversLimit
 * @property {string} runId
 * @property {number} runNumber
 * @property {number} lastSeq
 * @property {number} innings
 * @property {number} currentOver
 * @property {number} ballInOver
 * @property {number|null} target
 * @property {number} innings1Runs
 * @property {number} innings1Wickets
 * @property {number} innings1Balls
 * @property {number} innings2Runs
 * @property {number} innings2Wickets
 * @property {number} innings2Balls
 * @property {boolean} demo
 * @property {string} updatedAt
 *
 * @typedef {Object} BallDto
 * @property {"ball"} type
 * @property {string} matchId
 * @property {string} runId
 * @property {number} seq
 * @property {number} innings
 * @property {number} over
 * @property {number} ballInOver
 * @property {string} batter
 * @property {string} bowler
 * @property {string} nonStriker
 * @property {number} runsBat
 * @property {number} extras
 * @property {"NONE"|"WIDE"|"NO_BALL"|"BYE"|"LEG_BYE"} extraType
 * @property {boolean} wicket
 * @property {boolean} isLegal
 * @property {string} timestamp
 *
 * @typedef {Object} BatterStatDto
 * @property {string} name
 * @property {number} runs
 * @property {number} ballsFaced
 * @property {number} fours
 * @property {number} sixes
 * @property {number} strikeRate
 * @property {boolean} out
 * @property {boolean} onStrike
 *
 * @typedef {Object} BowlerStatDto
 * @property {string} name
 * @property {string} overs
 * @property {number} legalBalls
 * @property {number} runsConceded
 * @property {number} wickets
 * @property {number} economy
 *
 * @typedef {Object} ScorecardDto
 * @property {string} matchId
 * @property {string} title
 * @property {string} teamA
 * @property {string} teamB
 * @property {string} runId
 * @property {number} runNumber
 * @property {string} status
 * @property {number} innings
 * @property {number} oversLimit
 * @property {number} runs
 * @property {number} wickets
 * @property {number} legalBalls
 * @property {string} overs
 * @property {number} runRate
 * @property {number|null} target
 * @property {number|null} requiredRuns
 * @property {{total:number,wides:number,noBalls:number,byes:number,legByes:number}} extras
 * @property {BatterStatDto[]} batters
 * @property {BowlerStatDto[]} bowlers
 * @property {{runs:number,wickets:number,legalBalls:number,overs:string}|null} innings1
 * @property {number} lastSeq
 *
 * @typedef {Object} FullBatterDto
 * @property {string} name
 * @property {number} runs
 * @property {number} ballsFaced
 * @property {number} fours
 * @property {number} sixes
 * @property {number} strikeRate
 * @property {boolean} out
 * @property {boolean} onStrike
 * @property {string} dismissal
 *
 * @typedef {Object} FullBowlerDto
 * @property {string} name
 * @property {string} overs
 * @property {number} legalBalls
 * @property {number} maidens
 * @property {number} runsConceded
 * @property {number} wickets
 * @property {number} economy
 *
 * @typedef {Object} FallOfWicketDto
 * @property {number} wicketNumber
 * @property {number} score
 * @property {string} over
 * @property {string} batter
 * @property {string|null} wicketType
 *
 * @typedef {Object} FullInningsDto
 * @property {number} innings
 * @property {boolean} started
 * @property {string} battingTeam
 * @property {string} bowlingTeam
 * @property {number} runs
 * @property {number} wickets
 * @property {number} legalBalls
 * @property {string} overs
 * @property {number} runRate
 * @property {{total:number,wides:number,noBalls:number,byes:number,legByes:number}} extras
 * @property {FullBatterDto[]} batters
 * @property {string[]} yetToBat
 * @property {FullBowlerDto[]} bowlers
 * @property {FallOfWicketDto[]} fallOfWickets
 *
 * @typedef {Object} FullScorecardDto
 * @property {string} matchId
 * @property {string} title
 * @property {string} teamA
 * @property {string} teamB
 * @property {string} runId
 * @property {number} runNumber
 * @property {string} status
 * @property {number} oversLimit
 * @property {number} activeInnings
 * @property {number|null} target
 * @property {number} lastSeq
 * @property {FullInningsDto} innings1
 * @property {FullInningsDto} innings2
 *
 * @typedef {Object} CommentaryEvent
 * @property {"commentary"} type
 * @property {string} matchId
 * @property {number} seq
 * @property {string} text
 *
 * @typedef {Object} CommentaryHistoryItem
 * @property {number} seq
 * @property {string} text
 *
 * @typedef {Object} LeaderboardEntryDto
 * @property {number} rank
 * @property {string} userId
 * @property {string} name
 * @property {number} totalPoints
 * @property {number} exactHits
 * @property {number} adjacentHits
 * @property {number} predictionsScored
 *
 * @typedef {Object} ChatMessageDto
 * @property {"chat"} type
 * @property {string} id
 * @property {string} matchId
 * @property {string} userId
 * @property {string} userName
 * @property {string} text
 * @property {string} createdAt
 *
 * @typedef {Object} InningsSummaryDto
 * @property {"summary"} type
 * @property {string} matchId
 * @property {string} runId
 * @property {number} innings
 * @property {number} runs
 * @property {number} wickets
 * @property {string} overs
 * @property {string[]} highlights
 * @property {"LLM"|"TEMPLATE"} source
 * @property {string} createdAt
 */

export {};
