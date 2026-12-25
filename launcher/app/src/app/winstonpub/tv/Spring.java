package app.winstonpub.tv;

import java.util.HashMap;

/** Damped spring advanced analytically. Profiles share the coefficients for a frame. */
final class Spring {
    float value, velocity, target;
    private static final HashMap<Long, Profile> profiles = new HashMap<>();
    private final Profile profile;

    private static final class Profile {
        final double decay, omega2, frequency;
        final double damping;
        private float lastDt=Float.NaN;
        private double a,b,c,d;
        Profile(float response,float damping) {
            double omega=2*Math.PI/response;
            this.damping=damping;
            decay=damping*omega; omega2=omega*omega;
            frequency=Math.sqrt(Math.abs(omega2-decay*decay));
        }
        // HomeView advances springs on the UI thread, with the same dt for every spring.
        void prepare(float dt) {
            if(dt==lastDt) return;
            lastDt=dt;
            double f=frequency, e=Math.exp(-decay*dt), cosine, sine;
            if(Math.abs(damping-1)<0.00001 || f<0.00001) {
                cosine=1; sine=dt;
            } else if(damping<1) {
                cosine=Math.cos(f*dt); sine=Math.sin(f*dt)/f;
            } else {
                cosine=Math.cosh(f*dt); sine=Math.sinh(f*dt)/f;
            }
            a=e*(cosine+decay*sine);
            b=e*sine;
            c=-e*omega2*sine;
            d=e*(cosine-decay*sine);
        }
    }

    Spring(float response,float damping,float initial) {
        long key=((long)Float.floatToIntBits(response)<<32) | (Float.floatToIntBits(damping)&0xffffffffL);
        synchronized(profiles) {
            Profile p=profiles.get(key);
            if(p==null) {p=new Profile(response,damping);profiles.put(key,p);}
            profile=p;
        }
        value=target=initial;
    }
    void snap(float v) {value=target=v;velocity=0;}
    boolean step(float dt) {
        if(settled()) {value=target;velocity=0;return false;}
        if(dt<=0) return true;
        profile.prepare(dt);
        double x=value-target, v=velocity;
        value=target+(float)(profile.a*x+profile.b*v);
        velocity=(float)(profile.c*x+profile.d*v);
        return true;
    }
    boolean settled() {
        return Math.abs(value-target)<0.0008f && Math.abs(velocity)<0.004f;
    }
}
