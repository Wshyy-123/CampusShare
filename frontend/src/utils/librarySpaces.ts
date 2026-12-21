export const roomRules:Record<string,{label:string;min:number;cap:number;open:number;close:number;durations:number[]}>={
 SEMINAR_2:{label:"研讨间 · 2–4 人",min:2,cap:4,open:480,close:1200,durations:[60,90,120,150,180]},
 SEMINAR_3:{label:"研讨间 · 3–4 人",min:3,cap:4,open:480,close:1200,durations:[60,90,120,150,180]},
 SEMINAR_6:{label:"研讨间 · 6–8 人",min:6,cap:8,open:480,close:1200,durations:[60,90,120,150,180]},
 CAREER_ROOM:{label:"职达空间",min:1,cap:1,open:480,close:1200,durations:[60,90,120]},
 QUIET_POD:{label:"单人静音舱",min:1,cap:1,open:450,close:1320,durations:[30,60,90,120]},
 GROUP_POD:{label:"多人静音舱",min:2,cap:4,open:480,close:1200,durations:[60,90,120,150,180]},
};
export const multiLink=(room?:string)=>({path:"/resources",query:{kind:"DISCUSSION_ROOM",room}});
