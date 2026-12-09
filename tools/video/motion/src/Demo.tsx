import React from 'react';
import {AbsoluteFill, Audio, Sequence, staticFile} from 'remotion';
import {PhoneBeat} from './Beats';
import {Background} from './parts';
import {Close, Hook, Tech} from './Scenes';
import {DATA, sec} from './theme';

export const Demo: React.FC = () => (
  <AbsoluteFill>
    <Background />
    {DATA.beats.map((b) => (
      <Sequence key={b.id} from={sec(b.start)} durationInFrames={sec(b.dur)}>
        {b.id === 'v01-hook' ? <Hook beat={b} /> : b.id === 'v10-built' ? <Tech beat={b} /> : b.id === 'v11-close' ? <Close beat={b} /> : <PhoneBeat beat={b} />}
        <Sequence from={sec(b.pre)}>
          <Audio src={staticFile(b.audio)} />
        </Sequence>
      </Sequence>
    ))}
    <Audio src={staticFile('music.wav')} volume={0.8} />
  </AbsoluteFill>
);
