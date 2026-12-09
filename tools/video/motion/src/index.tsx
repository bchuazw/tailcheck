import React from 'react';
import {Composition, registerRoot} from 'remotion';
import {Demo} from './Demo';
import {DATA, sec} from './theme';

const Root: React.FC = () => (
  <Composition id="Demo" component={Demo} durationInFrames={sec(DATA.total)} fps={30} width={1920} height={1080} />
);

registerRoot(Root);
