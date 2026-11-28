package dev.capsulearena.battle;
import java.util.*;
/** Pure presentation carrier. Keeps source-canvas tests independent of Minecraft
 * packet classes and their runtime bootstrap. Authority stays in the service. */
public record SourceRoomView(UUID room,long revision,UUID host,int mode,int phase,int winner,int status,List<Seat> seats,int roomType,int aiDifficulty) {
    public SourceRoomView(UUID room,long revision,UUID host,int mode,int phase,int winner,int status,List<Seat> seats,int roomType) {
        this(room,revision,host,mode,phase,winner,status,seats,roomType,1);
    }
    public SourceRoomView(UUID room,long revision,UUID host,int mode,int phase,int winner,int status,List<Seat> seats) {
        this(room,revision,host,mode,phase,winner,status,seats,2);
    }
    public record Seat(UUID pilot,int unit,int team,boolean ready,List<Integer> banks,int shipId,int stars,int kills,int deaths,int rank) {
        public Seat {banks=List.copyOf(banks);}
        public Seat(UUID pilot,int unit,int team,boolean ready,List<Integer> banks,int shipId){this(pilot,unit,team,ready,banks,shipId,0,0,0,0);}
        public Seat(UUID pilot,int unit,int team,boolean ready){this(pilot,unit,team,ready,List.of(unit),0);}
    }
    public SourceRoomView {seats=List.copyOf(seats);}
    /** A periodic authority refresh is not a new Screen. Rebuilding an
     * identical canvas destroys hover/pressed state (and render observers).
     * In RESULTS the source binding shows winner, not the transient status9
     * notification versus periodic status0; keep that canvas stable too. */
    public boolean sameCanvas(SourceRoomView other) {
        return other!=null && room.equals(other.room) && revision==other.revision && host.equals(other.host)
                && mode==other.mode && aiDifficulty==other.aiDifficulty && roomType==other.roomType && phase==other.phase && winner==other.winner && seats.equals(other.seats)
                && (phase==3 || status==other.status);
    }
}
